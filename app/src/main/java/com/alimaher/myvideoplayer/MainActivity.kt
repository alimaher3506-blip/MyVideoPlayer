package com.alimaher.myvideoplayer

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import com.alimaher.myvideoplayer.player.Page9PlayerScreen
import com.alimaher.myvideoplayer.player.PlayerUseCases
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private val PurpleDeep = Color(0xFF000000)
private val Purple = Color(0xFF141414)
private val Violet = Color(0xFFFF6D00)
private val Orange = Color(0xFFFF6D00)
private val Panel = Color(0xFF141414)
private val Gradient = Brush.verticalGradient(listOf(Color.Black, Color(0xFF0A0A0A)))

data class Video(val id: Long, val name: String, val uri: Uri, val size: Long, val duration: Long, val folder: String, val date: Long)
enum class Page { HOME, SETTINGS, PLAYER }
enum class HomeTab { VIDEOS, FOLDERS, HISTORY }
private fun PlayerPrefs.encode() = listOf(rememberSpeed, rememberBrightness, rememberAspect, resumePlayback, haptics, volumeGesture, brightnessGesture, seekGesture, doubleTap, longPress).joinToString(",")
private fun decodePrefs(raw: String): PlayerPrefs = raw.split(",").let { v -> if (v.size != 10) PlayerPrefs() else PlayerPrefs(v[0].toBoolean(),v[1].toBoolean(),v[2].toBoolean(),v[3].toBoolean(),v[4].toBoolean(),v[5].toBoolean(),v[6].toBoolean(),v[7].toBoolean(),v[8].toBoolean(),v[9].toBoolean()) }

data class PlayerPrefs(
    val rememberSpeed: Boolean = true,
    val rememberBrightness: Boolean = false,
    val rememberAspect: Boolean = true,
    val resumePlayback: Boolean = true,
    val haptics: Boolean = false,
    val volumeGesture: Boolean = true,
    val brightnessGesture: Boolean = true,
    val seekGesture: Boolean = true,
    val doubleTap: Boolean = true,
    val longPress: Boolean = true
)

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { NovaPlayerApp() } }

    private fun queryVideos(): List<Video> {
        val out = mutableListOf<Video>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED)
        contentResolver.query(collection, projection, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID); val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE); val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val folder = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME); val date = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            while (c.moveToNext()) out += Video(c.getLong(id), c.getString(name) ?: "Video", ContentUris.withAppendedId(collection, c.getLong(id)), c.getLong(size), c.getLong(duration), c.getString(folder) ?: "الفيديوهات", c.getLong(date))
        }
        return out
    }

    @Composable private fun NovaPlayerApp() {
        var videos by remember { mutableStateOf(emptyList<Video>()) }
        var page by rememberSaveable { mutableStateOf(Page.HOME) }; var selectedUri by rememberSaveable { mutableStateOf<String?>(null) }
        val selected = videos.firstOrNull { it.uri.toString() == selectedUri }
        val context = LocalContext.current
        val useCases = remember(context) { PlayerUseCases(context) }
        val scope = rememberCoroutineScope()
        val storedPrefs by useCases.observeHomePreferences().collectAsState(initial = "")
        val prefs = remember(storedPrefs) { decodePrefs(storedPrefs) }
        val theme by useCases.observeTheme().collectAsState(initial = 0)
        val accent = Orange
        val updatePrefs: (PlayerPrefs) -> Unit = { next -> scope.launch { useCases.saveHomePreferences(next.encode()) } }
        val setTheme: (Int) -> Unit = { next -> scope.launch { useCases.saveTheme(next) } }
        val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) videos = queryVideos() }
        LaunchedEffect(Unit) { if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) videos = queryVideos() else launcher.launch(permission) }
        val activeBackground = if (theme == 0) Color.Black else Color(0xFF141414)
        val activeAccent = if (theme == 0) Orange else accent
        MaterialTheme(colorScheme = darkColorScheme(primary = activeAccent, secondary = Violet, background = activeBackground, surface = Panel)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            when (page) {
                Page.HOME -> Home(videos, { selectedUri = it.uri.toString(); page = Page.PLAYER }, { page = Page.SETTINGS }, theme, setTheme, accent)
                Page.SETTINGS -> Settings(prefs, updatePrefs, theme, setTheme, accent, { }, { page = Page.HOME })
                Page.PLAYER -> {
                    val playerVideo = selected ?: selectedUri?.let { raw -> Uri.parse(raw).let { uri -> Video(-1L, uri.lastPathSegment ?: "Video", uri, 0L, 0L, "", 0L) } }
                    playerVideo?.let {
                        Page9PlayerScreen(video = it, queue = videos, onBack = { page = Page.HOME })
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Home(videos: List<Video>, open: (Video) -> Unit, settings: () -> Unit, theme: Int, setTheme: (Int) -> Unit, accent: Color) {
    var tab by remember { mutableStateOf(HomeTab.VIDEOS) }; var query by remember { mutableStateOf("") }; var filter by remember { mutableStateOf("كل المجلدات") }
    val visible = videos.filter { it.name.contains(query, true) && (filter == "كل المجلدات" || it.folder == filter) }
    Box(Modifier.fillMaxSize().background(Gradient)) {
        Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) }, actions = { IconButton({}) { Icon(Icons.Default.Cast, "Cast", tint = Color.White) }; IconButton(settings) { Icon(Icons.Default.Settings, "Settings", tint = Color.White) } }) }, bottomBar = { NavigationBar(containerColor = PurpleDeep.copy(.96f)) { NavigationBarItem(tab == HomeTab.VIDEOS, { tab = HomeTab.VIDEOS }, icon = { Icon(Icons.Default.VideoLibrary, null) }, label = { Text("الفيديوهات") }); NavigationBarItem(tab == HomeTab.FOLDERS, { tab = HomeTab.FOLDERS }, icon = { Icon(Icons.Default.Folder, null) }, label = { Text("المجلدات") }); NavigationBarItem(tab == HomeTab.HISTORY, { tab = HomeTab.HISTORY }, icon = { Icon(Icons.Default.History, null) }, label = { Text("السجل") }) } }) { pad ->
            LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("البحث عن فيديوهات") }, leadingIcon = { Icon(Icons.Default.Search, null) }, colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Panel.copy(.75f), focusedContainerColor = Panel, unfocusedBorderColor = Color.Transparent, focusedBorderColor = accent)) }
                item { LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { item { FilterChip(filter == "كل المجلدات", { filter = "كل المجلدات" }, label = { Text("كل المجلدات") }, leadingIcon = { Icon(Icons.Default.Folder, null) }) }; item { FilterChip(filter == "السجل", { filter = "السجل" }, label = { Text("السجل") }, leadingIcon = { Icon(Icons.Default.History, null) }) }; videos.map { it.folder }.distinct().take(5).forEach { folder -> item { FilterChip(filter == folder, { filter = folder }, label = { Text(folder) }) } } } }
                if (visible.isNotEmpty()) { item { Text("شاهدتها مؤخرًا", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }; item { LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { visible.take(8).forEach { item { CompactVideoCard(it, accent, open) } } } } }
                item { Text(if (tab == HomeTab.FOLDERS) "المجلدات" else if (tab == HomeTab.HISTORY) "السجل" else "كل الفيديوهات", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                when (tab) { HomeTab.FOLDERS -> items(videos.groupBy { it.folder }.toList()) { (folder, items) -> FolderRow(folder, items.size, accent) }; else -> items(visible, key = { it.id }) { VideoRow(it, accent, open) } }
            }
        }
    }
}

@Composable private fun Thumbnail(video: Video, modifier: Modifier = Modifier, accent: Color = Orange) { val context = LocalContext.current; val loader = remember(context) { ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build() }; Box(modifier.clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Purple, Violet)))) { AsyncImage(video.uri, null, imageLoader = loader, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.fillMaxWidth().height(4.dp).align(Alignment.BottomCenter).background(accent)); Text(format(video.duration), color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(.75f)).padding(horizontal = 6.dp, vertical = 3.dp)) } }
@Composable private fun CompactVideoCard(video: Video, accent: Color, open: (Video) -> Unit) { Column(Modifier.width(190.dp).clickable { open(video) }) { Thumbnail(video, Modifier.fillMaxWidth().height(108.dp), accent); Text(video.name, color = Color.White, maxLines = 1, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp)) } }
@Composable private fun VideoRow(video: Video, accent: Color, open: (Video) -> Unit) { Row(Modifier.fillMaxWidth().clickable { open(video) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Thumbnail(video, Modifier.size(132.dp, 74.dp), accent); Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(video.name, color = Color.White, maxLines = 2); Text("${video.size / 1024 / 1024} MB  •  ${video.folder}", color = Color.LightGray, fontSize = 12.sp); Text("جديد", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold) }; Icon(Icons.Default.MoreVert, null, tint = Color.LightGray) } }
@Composable private fun FolderRow(folder: String, count: Int, accent: Color) { ListItem(headlineContent = { Text(folder, color = Color.White) }, supportingContent = { Text("$count videos", color = Color.LightGray) }, leadingContent = { Icon(Icons.Default.Folder, null, tint = accent) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Settings(prefs: PlayerPrefs, update: (PlayerPrefs) -> Unit, theme: Int, setTheme: (Int) -> Unit, accent: Color, setAccent: (Color) -> Unit, back: () -> Unit) {
    BackHandler(enabled = true, onBack = back)
    var selectedTheme by remember(theme) { mutableIntStateOf(theme) }; val swatches = listOf(Brush.linearGradient(listOf(Color.Black, Color(0xFF141414))), Brush.linearGradient(listOf(Color(0xFF141414), Orange)), Brush.linearGradient(listOf(Color(0xFF0D47A1), Color(0xFF00ACC1))), Brush.linearGradient(listOf(Color(0xFF4A148C), Color(0xFFE91E63))))
    Box(Modifier.fillMaxSize().background(Gradient)) { Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar(title = { Text("الإعدادات والمظهر") }, navigationIcon = { IconButton(back) { Icon(Icons.Default.ArrowBack, "رجوع") } }) }) { pad -> LazyColumn(Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Text("اختيار المظهر", color = accent, style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                swatches.forEachIndexed { index, brush ->
                    item {
                        Box(Modifier.size(120.dp, 82.dp).clip(RoundedCornerShape(14.dp)).background(brush).border(if (selectedTheme == index) 3.dp else 0.dp, accent, RoundedCornerShape(14.dp)).clickable { selectedTheme = index }) {
                            Text(if (selectedTheme == index) "محدد" else "معاينة", color = Color.White, modifier = Modifier.align(Alignment.Center), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Button({ setTheme(selectedTheme) }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = accent)) { Text("تطبيق") }
        }
        item { Text("حفظ التشغيل", color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp)); SettingSwitch("استكمال التشغيل", prefs.resumePlayback) { update(prefs.copy(resumePlayback = it)) }; SettingSwitch("تذكر السرعة", prefs.rememberSpeed) { update(prefs.copy(rememberSpeed = it)) }; SettingSwitch("تذكر السطوع", prefs.rememberBrightness) { update(prefs.copy(rememberBrightness = it)) }; SettingSwitch("تذكر نسبة العرض", prefs.rememberAspect) { update(prefs.copy(rememberAspect = it)) } }
        item { Text("الإيماءات", color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp)); SettingSwitch("إيماءة الصوت", prefs.volumeGesture) { update(prefs.copy(volumeGesture = it)) }; SettingSwitch("إيماءة السطوع", prefs.brightnessGesture) { update(prefs.copy(brightnessGesture = it)) }; SettingSwitch("إيماءة التنقل", prefs.seekGesture) { update(prefs.copy(seekGesture = it)) }; SettingSwitch("النقر المزدوج للتنقل", prefs.doubleTap) { update(prefs.copy(doubleTap = it)) }; SettingSwitch("سرعة الضغط المطول", prefs.longPress) { update(prefs.copy(longPress = it)) }; SettingSwitch("الاهتزاز اللمسي", prefs.haptics) { update(prefs.copy(haptics = it)) } }
    } } }
}
@Composable private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) { ListItem(headlineContent = { Text(label, color = Color.White) }, trailingContent = { Switch(checked, onChange) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent)) }

fun format(ms: Long): String = String.format("%d:%02d", TimeUnit.MILLISECONDS.toMinutes(ms), TimeUnit.MILLISECONDS.toSeconds(ms) % 60)

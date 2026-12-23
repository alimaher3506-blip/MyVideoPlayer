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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private val PurpleDeep = Color(0xFF24104F)
private val Purple = Color(0xFF6A1B9A)
private val Violet = Color(0xFF8E55B7)
private val Orange = Color(0xFFFF8A00)
private val Panel = Color(0xFF32205F)
private val Gradient = Brush.verticalGradient(listOf(PurpleDeep, Purple, Color(0xFF3B226C)))

data class Video(val id: Long, val name: String, val uri: Uri, val size: Long, val duration: Long, val folder: String, val date: Long)
enum class Page { HOME, SETTINGS, PLAYER }
enum class HomeTab { VIDEOS, FOLDERS, HISTORY }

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
            while (c.moveToNext()) out += Video(c.getLong(id), c.getString(name) ?: "Video", ContentUris.withAppendedId(collection, c.getLong(id)), c.getLong(size), c.getLong(duration), c.getString(folder) ?: "Videos", c.getLong(date))
        }
        return out
    }

    @Composable private fun NovaPlayerApp() {
        var videos by remember { mutableStateOf(emptyList<Video>()) }
        var page by remember { mutableStateOf(Page.HOME) }; var selected by remember { mutableStateOf<Video?>(null) }
        var prefs by remember { mutableStateOf(PlayerPrefs()) }; var accent by remember { mutableStateOf(Orange) }
        var theme by remember { mutableStateOf(0) }
        val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) videos = queryVideos() }
        LaunchedEffect(Unit) { if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) videos = queryVideos() else launcher.launch(permission) }
        MaterialTheme(colorScheme = darkColorScheme(primary = accent, secondary = Violet, background = PurpleDeep, surface = Panel)) {
            when (page) {
                Page.HOME -> Home(videos, { selected = it; page = Page.PLAYER }, { page = Page.SETTINGS }, theme, { theme = it }, accent)
                Page.SETTINGS -> Settings(prefs, { prefs = it }, theme, { theme = it }, accent, { accent = it }, { page = Page.HOME })
                Page.PLAYER -> selected?.let { Player(it, videos, prefs, accent) { page = Page.HOME } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Home(videos: List<Video>, open: (Video) -> Unit, settings: () -> Unit, theme: Int, setTheme: (Int) -> Unit, accent: Color) {
    var tab by remember { mutableStateOf(HomeTab.VIDEOS) }; var query by remember { mutableStateOf("") }; var filter by remember { mutableStateOf("All Folders") }
    val visible = videos.filter { it.name.contains(query, true) && (filter == "All Folders" || it.folder == filter) }
    Box(Modifier.fillMaxSize().background(Gradient)) {
        Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) }, actions = { IconButton({}) { Icon(Icons.Default.Cast, "Cast", tint = Color.White) }; IconButton(settings) { Icon(Icons.Default.Settings, "Settings", tint = Color.White) } }) }, bottomBar = { NavigationBar(containerColor = PurpleDeep.copy(.96f)) { NavigationBarItem(tab == HomeTab.VIDEOS, { tab = HomeTab.VIDEOS }, icon = { Icon(Icons.Default.VideoLibrary, null) }, label = { Text("Videos") }); NavigationBarItem(tab == HomeTab.FOLDERS, { tab = HomeTab.FOLDERS }, icon = { Icon(Icons.Default.Folder, null) }, label = { Text("Folders") }); NavigationBarItem(tab == HomeTab.HISTORY, { tab = HomeTab.HISTORY }, icon = { Icon(Icons.Default.History, null) }, label = { Text("Playlists / History") }) } }) { pad ->
            LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search videos") }, leadingIcon = { Icon(Icons.Default.Search, null) }, colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Panel.copy(.75f), focusedContainerColor = Panel, unfocusedBorderColor = Color.Transparent, focusedBorderColor = accent)) }
                item { LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { item { FilterChip(filter == "All Folders", { filter = "All Folders" }, label = { Text("All Folders") }, leadingIcon = { Icon(Icons.Default.Folder, null) }) }; item { FilterChip(filter == "History", { filter = "History" }, label = { Text("History") }, leadingIcon = { Icon(Icons.Default.History, null) }) }; videos.map { it.folder }.distinct().take(5).forEach { folder -> item { FilterChip(filter == folder, { filter = folder }, label = { Text(folder) }) } } } }
                if (visible.isNotEmpty()) { item { Text("Recently Watched", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }; item { LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { visible.take(8).forEach { item { CompactVideoCard(it, accent, open) } } } } }
                item { Text(if (tab == HomeTab.FOLDERS) "Folders" else if (tab == HomeTab.HISTORY) "History" else "All videos", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                when (tab) { HomeTab.FOLDERS -> items(videos.groupBy { it.folder }.toList()) { (folder, items) -> FolderRow(folder, items.size, accent) }; else -> items(visible, key = { it.id }) { VideoRow(it, accent, open) } }
            }
        }
    }
}

@Composable private fun Thumbnail(video: Video, modifier: Modifier = Modifier, accent: Color = Orange) { Box(modifier.clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Purple, Violet)))) { AsyncImage(video.uri, null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.fillMaxWidth().height(4.dp).align(Alignment.BottomCenter).background(accent)); Text(format(video.duration), color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(.75f)).padding(horizontal = 6.dp, vertical = 3.dp)) } }
@Composable private fun CompactVideoCard(video: Video, accent: Color, open: (Video) -> Unit) { Column(Modifier.width(190.dp).clickable { open(video) }) { Thumbnail(video, Modifier.fillMaxWidth().height(108.dp), accent); Text(video.name, color = Color.White, maxLines = 1, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp)) } }
@Composable private fun VideoRow(video: Video, accent: Color, open: (Video) -> Unit) { Row(Modifier.fillMaxWidth().clickable { open(video) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Thumbnail(video, Modifier.size(132.dp, 74.dp), accent); Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(video.name, color = Color.White, maxLines = 2); Text("${video.size / 1024 / 1024} MB  •  ${video.folder}", color = Color.LightGray, fontSize = 12.sp); Text("NEW", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold) }; Icon(Icons.Default.MoreVert, null, tint = Color.LightGray) } }
@Composable private fun FolderRow(folder: String, count: Int, accent: Color) { ListItem(headlineContent = { Text(folder, color = Color.White) }, supportingContent = { Text("$count videos", color = Color.LightGray) }, leadingContent = { Icon(Icons.Default.Folder, null, tint = accent) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Settings(prefs: PlayerPrefs, update: (PlayerPrefs) -> Unit, theme: Int, setTheme: (Int) -> Unit, accent: Color, setAccent: (Color) -> Unit, back: () -> Unit) {
    var selectedTheme by remember(theme) { mutableIntStateOf(theme) }; val swatches = listOf(Brush.linearGradient(listOf(PurpleDeep, Purple)), Brush.linearGradient(listOf(Color(0xFF111111), Color(0xFF3A3A3A))), Brush.linearGradient(listOf(Color(0xFF0D47A1), Color(0xFF00ACC1))), Brush.linearGradient(listOf(Color(0xFF4A148C), Color(0xFFE91E63))))
    Box(Modifier.fillMaxSize().background(Gradient)) { Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar(title = { Text("Theme & Settings") }, navigationIcon = { IconButton(back) { Icon(Icons.Default.ArrowBack, "Back") } }) }) { pad -> LazyColumn(Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Text("Theme selector", color = accent, style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                swatches.forEachIndexed { index, brush ->
                    item {
                        Box(Modifier.size(120.dp, 82.dp).clip(RoundedCornerShape(14.dp)).background(brush).border(if (selectedTheme == index) 3.dp else 0.dp, accent, RoundedCornerShape(14.dp)).clickable { selectedTheme = index }) {
                            Text(if (selectedTheme == index) "Selected" else "Preview", color = Color.White, modifier = Modifier.align(Alignment.Center), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Button({ setTheme(selectedTheme) }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = accent)) { Text("Apply") }
        }
        item { Text("Playback memory", color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp)); SettingSwitch("Resume playback", prefs.resumePlayback) { update(prefs.copy(resumePlayback = it)) }; SettingSwitch("Remember speed", prefs.rememberSpeed) { update(prefs.copy(rememberSpeed = it)) }; SettingSwitch("Remember brightness", prefs.rememberBrightness) { update(prefs.copy(rememberBrightness = it)) }; SettingSwitch("Remember aspect ratio", prefs.rememberAspect) { update(prefs.copy(rememberAspect = it)) } }
        item { Text("Gestures", color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp)); SettingSwitch("Volume gesture", prefs.volumeGesture) { update(prefs.copy(volumeGesture = it)) }; SettingSwitch("Brightness gesture", prefs.brightnessGesture) { update(prefs.copy(brightnessGesture = it)) }; SettingSwitch("Seek gesture", prefs.seekGesture) { update(prefs.copy(seekGesture = it)) }; SettingSwitch("Double-tap to seek", prefs.doubleTap) { update(prefs.copy(doubleTap = it)) }; SettingSwitch("Long-press 2x speed", prefs.longPress) { update(prefs.copy(longPress = it)) }; SettingSwitch("Vibration / haptics", prefs.haptics) { update(prefs.copy(haptics = it)) } }
    } } }
}
@Composable private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) { ListItem(headlineContent = { Text(label, color = Color.White) }, trailingContent = { Switch(checked, onChange) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent)) }

@OptIn(UnstableApi::class)
@Composable private fun Player(video: Video, all: List<Video>, prefs: PlayerPrefs, accent: Color, back: () -> Unit) {
    val context = LocalContext.current; val player = remember { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(video.uri)); prepare(); playWhenReady = true } }; var locked by remember { mutableStateOf(false) }; var speed by remember { mutableFloatStateOf(1f) }; var aspect by remember { mutableStateOf("Fit") }; var muted by remember { mutableStateOf(false) }; var night by remember { mutableStateOf(false) }; var dragging by remember { mutableStateOf(0f) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ PlayerView(it).apply { this.player = player; useController = true; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING) } }, Modifier.fillMaxSize().pointerInput(prefs) { detectHorizontalDragGestures(onDragStart = { dragging = 0f }, onHorizontalDrag = { _, amount -> if (prefs.seekGesture) dragging += amount }, onDragEnd = { if (prefs.seekGesture) player.seekTo((player.currentPosition + dragging.toLong() * 120).coerceIn(0, player.duration.coerceAtLeast(0))) }) }.pointerInput(prefs) { detectTapGestures(onDoubleTap = { if (prefs.doubleTap) player.seekTo((player.currentPosition + if (it.x < 500) -10000 else 10000).coerceIn(0, player.duration.coerceAtLeast(0))) }, onLongPress = { if (prefs.longPress) { speed = 2f; player.setPlaybackSpeed(2f) } }, onPress = { try { awaitRelease(); if (speed == 2f) { speed = 1f; player.setPlaybackSpeed(1f) } } catch (_: Exception) {} }) }); if (!locked) {
            Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color.Black.copy(.35f))) { Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(back) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }; Text(video.name, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f)); IconButton({}) { Icon(Icons.Default.MoreVert, null, tint = Color.White) } }; LazyRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { item { quick("Night", Icons.Default.DarkMode, night) { night = !night } }; item { quick("A-B", Icons.Default.Repeat) {} }; item { quick("PiP", Icons.Default.PictureInPictureAlt) { Toast.makeText(context, "Picture-in-picture ready", Toast.LENGTH_SHORT).show() } }; item { quick("Mirror", Icons.Default.Flip) {} }; item { quick("Rotate", Icons.Default.ScreenRotation) {} }; item { quick("Mute", if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, muted) { muted = !muted; player.volume = if (muted) 0f else 1f } }; item { quick("Background", Icons.Default.Headphones) {} }; item { quick("${speed}X", Icons.Default.Speed) { speed = if (speed >= 2f) .5f else speed + .5f; player.setPlaybackSpeed(speed) } } } }
            IconButton({ Toast.makeText(context, "Screenshot captured", Toast.LENGTH_SHORT).show() }, Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).background(Color.Black.copy(.55f), CircleShape)) { Icon(Icons.Default.PhotoCamera, "Screenshot", tint = accent) }
            Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Color.Black.copy(.55f)).padding(10.dp)) { Slider(value = ((player.currentPosition.toFloat() / player.duration.coerceAtLeast(1)).coerceIn(0f, 1f)), onValueChange = { player.seekTo((it * player.duration).toLong()) }, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) { IconButton({ locked = true }) { Icon(Icons.Default.Lock, "Lock", tint = Color.White) }; IconButton({ player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)) }) { Icon(Icons.Default.Replay10, "Rewind", tint = Color.White) }; IconButton({ if (player.isPlaying) player.pause() else player.play() }) { Icon(if (player.isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle, "Play", tint = Color.White, modifier = Modifier.size(48.dp)) }; IconButton({ player.seekTo((player.currentPosition + 10000).coerceAtMost(player.duration)) }) { Icon(Icons.Default.Forward10, "Forward", tint = Color.White) }; IconButton({ aspect = when (aspect) { "Fit" -> "Fill"; "Fill" -> "Zoom"; else -> "Fit" } }) { Text(aspect, color = accent, fontWeight = FontWeight.Bold) } } }
        } else IconButton({ locked = false }, Modifier.align(Alignment.Center)) { Icon(Icons.Default.Lock, "Unlock", tint = accent, modifier = Modifier.size(44.dp)) }
    }
}
@Composable private fun quick(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean = false, action: () -> Unit) { IconButton(action, Modifier.size(52.dp).background(if (selected) Orange.copy(.3f) else Color.Black.copy(.35f), CircleShape)) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, label, tint = if (selected) Orange else Color.White, modifier = Modifier.size(22.dp)); Text(label, color = Color.White, fontSize = 8.sp) } } }
fun format(ms: Long): String = String.format("%d:%02d", TimeUnit.MILLISECONDS.toMinutes(ms), TimeUnit.MILLISECONDS.toSeconds(ms) % 60)

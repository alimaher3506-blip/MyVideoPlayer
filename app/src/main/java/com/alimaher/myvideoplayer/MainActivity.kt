package com.alimaher.myvideoplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import java.util.concurrent.TimeUnit

private val Orange = Color(0xFFFF6D00)
private val Charcoal = Color(0xFF121212)
private val Card = Color(0xFF1E1E1E)

data class Video(val id: Long, val name: String, val uri: Uri, val size: Long, val duration: Long, val folder: String, val date: Long)

enum class Page { HOME, SETTINGS, PLAYER }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { MyVideoPlayerApp() } }
    private fun queryVideos(): List<Video> {
        val result = mutableListOf<Video>(); val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED)
        contentResolver.query(collection, projection, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID); val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME); val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE); val dur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION); val folder = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME); val date = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            while (c.moveToNext()) result += Video(c.getLong(id), c.getString(name) ?: "Video", ContentUris.withAppendedId(collection, c.getLong(id)), c.getLong(size), c.getLong(dur), c.getString(folder) ?: "Videos", c.getLong(date))
        }; return result
    }
    @Composable fun MyVideoPlayerApp() {
        var videos by remember { mutableStateOf(emptyList<Video>()) }; var page by remember { mutableStateOf(Page.HOME) }; var selected by remember { mutableStateOf<Video?>(null) }; var query by remember { mutableStateOf("") }; var dark by remember { mutableStateOf(true) }; var accent by remember { mutableStateOf(Orange) }
        val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) videos = queryVideos() }
        LaunchedEffect(Unit) { if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) videos = queryVideos() else launcher.launch(permission) }
        MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = accent, background = Charcoal, surface = Card) else lightColorScheme(primary = accent)) {
            when (page) { Page.HOME -> Home(videos.filter { it.name.contains(query, true) }, query, { query = it }, { page = Page.SETTINGS }, { selected = it; page = Page.PLAYER }); Page.SETTINGS -> Settings(dark, { dark = it }, accent, { accent = it }, { page = Page.HOME }); Page.PLAYER -> selected?.let { Player(it, videos, { page = Page.HOME }) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Home(videos: List<Video>, query: String, onQuery: (String) -> Unit, settings: () -> Unit, open: (Video) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }; var searching by remember { mutableStateOf(false) }
    Scaffold(topBar = { TopAppBar(title = { if (searching) OutlinedTextField(query, onQuery, singleLine = true, placeholder = { Text(stringResource(R.string.search_videos)) }, modifier = Modifier.fillMaxWidth()) else Text(stringResource(R.string.app_name), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }, actions = { IconButton({ searching = !searching }) { Icon(Icons.Default.Search, "Search") }; IconButton(settings) { Icon(Icons.Default.Settings, "Settings") } }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.background)) { TabRow(tab, containerColor = Card, contentColor = Orange) { Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.videos)) }); Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.folders)) }) }; if (tab == 0) LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(videos, key = { it.id }) { VideoCard(it, open) } } else FolderList(videos) }
    }
}

@Composable fun VideoCard(video: Video, open: (Video) -> Unit) { Card(Modifier.fillMaxWidth().clickable { open(video) }, colors = CardDefaults.cardColors(containerColor = Card), shape = RoundedCornerShape(12.dp)) { Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(116.dp, 72.dp)) { AsyncImage(video.uri, contentDescription = null, modifier = Modifier.fillMaxSize()); Text(format(video.duration), color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(.75f)).padding(3.dp)) }; Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(video.name, maxLines = 2, color = Color.White); Text("${video.size / 1024 / 1024} MB  •  ${video.folder}", color = Color.LightGray, fontSize = 12.sp); if (System.currentTimeMillis() / 1000 - video.date < 604800) Text("NEW", color = Orange, fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) } } } }
@Composable fun FolderList(videos: List<Video>) { videos.groupBy { it.folder }.forEach { (folder, items) -> ListItem(headlineContent = { Text(folder) }, supportingContent = { Text("${items.size} videos") }, leadingContent = { Icon(Icons.Default.Folder, null, tint = Orange) }) } }

@Composable fun Player(video: Video, all: List<Video>, back: () -> Unit) { val context = androidx.compose.ui.platform.LocalContext.current; val player = remember { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(video.uri)); prepare(); playWhenReady = true } }; var locked by remember { mutableStateOf(false) }; var speed by remember { mutableFloatStateOf(1f) }; DisposableEffect(Unit) { onDispose { player.release() } }; Box(Modifier.fillMaxSize().background(Color.Black)) { AndroidView({ PlayerView(it).apply { this.player = player; useController = true; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING) } }, Modifier.fillMaxSize().pointerInput(Unit) { detectVerticalDragGestures { _, drag -> if (!locked) player.volume = (player.volume - drag / 1000f).coerceIn(0f, 1f) } }); if (!locked) Row(Modifier.fillMaxWidth().padding(8.dp).align(Alignment.TopCenter), verticalAlignment = Alignment.CenterVertically) { IconButton(back) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }; Text(video.name, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1); IconButton({ speed = if (speed == 2f) .5f else speed + .5f; player.setPlaybackSpeed(speed) }) { Text("${speed}x", color = Orange) }; IconButton({ locked = true }) { Icon(Icons.Default.Lock, "Lock", tint = Color.White) } } else IconButton({ locked = false }, Modifier.align(Alignment.Center)) { Icon(Icons.Default.Lock, "Unlock", tint = Orange, modifier = Modifier.size(42.dp)) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Settings(dark: Boolean, setDark: (Boolean) -> Unit, accent: Color, setAccent: (Color) -> Unit, back: () -> Unit) { Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { IconButton(back) { Icon(Icons.Default.ArrowBack, "Back") } }) }) { pad -> LazyColumn(Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { item { Text("Appearance", color = accent, style = MaterialTheme.typography.titleMedium); SettingSwitch("Dark charcoal theme", dark, setDark); Text("Accent color", modifier = Modifier.padding(top = 8.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { listOf(Orange, Color(0xFF00BCD4), Color(0xFF7C4DFF), Color(0xFF4CAF50)).forEach { c -> IconButton({ setAccent(c) }) { Icon(Icons.Default.Circle, null, tint = c, modifier = Modifier.size(32.dp)) } } } }; item { Text("Playback", color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp)); SettingSwitch("Resume playback", true, {}); SettingSwitch("Auto-play next", true, {}) }; item { Text("Gestures", color = accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp)); SettingSwitch("Volume gesture", true, {}); SettingSwitch("Brightness gesture", true, {}); SettingSwitch("Seek gesture", true, {}) } } } }
@Composable fun SettingSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) { ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(checked, change) }) }
fun format(ms: Long): String = String.format("%d:%02d", TimeUnit.MILLISECONDS.toMinutes(ms), TimeUnit.MILLISECONDS.toSeconds(ms) % 60)

package com.alimaher.myvideoplayer.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Handler
import android.os.Build
import android.os.Looper
import android.util.Rational
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.WindowManager
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.view.WindowCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.alimaher.myvideoplayer.R
import com.alimaher.myvideoplayer.Video
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.absoluteValue

private val PlayerBlack = Color(0xD9000000)

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun Page9PlayerScreen(video: Video, queue: List<Video>, onBack: () -> Unit, vm: PlayerViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(activity, lifecycleOwner) {
        val window = activity?.window
        val oldStatus = window?.statusBarColor
        val oldNavigation = window?.navigationBarColor
        val oldBrightness = window?.attributes?.screenBrightness
        val oldOrientation = activity?.requestedOrientation
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val lifecycle = lifecycleOwner.lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) vm.stopForLifecycle() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, true)
                if (oldStatus != null) window.statusBarColor = oldStatus
                if (oldNavigation != null) window.navigationBarColor = oldNavigation
                if (oldBrightness != null) window.attributes = window.attributes.apply { screenBrightness = oldBrightness }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (activity != null && oldOrientation != null) activity.requestedOrientation = oldOrientation
        }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var gestureSpeed by remember { mutableStateOf(false) }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            (state as? PlayerUiState.Ready)?.let { ready ->
                val media = MediaItem.Builder().setUri(ready.uri).setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(ready.title).build())
                    .setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("ar").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())).build()
                vm.dispatch(PlayerEvent.ReplaceMedia(media))
            }
        }
    }
    LaunchedEffect(video.uri, queue) { vm.dispatch(PlayerEvent.SetQueue(queue, video.uri.toString())); vm.dispatch(PlayerEvent.Open(video.uri, video.name)) }
    BackHandler(enabled = true) { vm.dispatch(PlayerEvent.Back); onBack() }
    LaunchedEffect(vm) {
        vm.effects.collect { effect -> when (effect) {
            is PlayerEffect.Toast -> android.widget.Toast.makeText(context, effect.text, android.widget.Toast.LENGTH_SHORT).show()
            PlayerEffect.RequestPip -> if (Build.VERSION.SDK_INT >= 26 && activity != null) {
                runCatching { activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
                    .onFailure { android.widget.Toast.makeText(context, context.getString(R.string.player_pip_unavailable), android.widget.Toast.LENGTH_SHORT).show() }
            } else android.widget.Toast.makeText(context, context.getString(R.string.player_pip_unavailable), android.widget.Toast.LENGTH_SHORT).show()
            PlayerEffect.MoveToBackground -> activity?.moveTaskToBack(true)
            is PlayerEffect.SetOrientation -> activity?.requestedOrientation = if (effect.landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            is PlayerEffect.SetWindowBrightness -> activity?.window?.attributes?.let { attrs -> attrs.screenBrightness = effect.value; activity.window.attributes = attrs }
            is PlayerEffect.SetSystemVolume -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                if (audio.isVolumeFixed) vm.feedbackForUi(context.getString(R.string.player_fixed_volume))
                else runCatching { audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (effect.value * max).roundToInt(), 0) }
                    .onFailure { vm.feedbackForUi(context.getString(R.string.player_fixed_volume)) }
            }
        } }
    }
    DisposableEffect(Unit) { onDispose { vm.dispatch(PlayerEvent.Back) } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        when (val current = state) {
            PlayerUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            PlayerUiState.Empty -> Text(stringResource(R.string.player_empty), Modifier.align(Alignment.Center), color = Color.White)
            is PlayerUiState.PermissionRequired -> PermissionNotice(current.rationale) {
                val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                context.startActivity(intent)
            }
            is PlayerUiState.Error -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(current.message, color = Color.White); if (current.retryable) Button({ vm.dispatch(PlayerEvent.Retry) }) { Text(stringResource(R.string.player_retry)) }
            }
            is PlayerUiState.Ready -> {
                val mediaPlayer = vm.mediaPlayer()
                val locked = current.locked
                AndroidView(factory = { ctx -> PlayerView(ctx).apply {
                    player = mediaPlayer; useController = false; resizeMode = when (current.aspectMode) { "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL; "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING); playerView = this
                } }, update = { view -> view.player = mediaPlayer; view.resizeMode = when (current.aspectMode) { "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL; "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }; playerView = view }, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = if (current.mirror) -1f else 1f)
                    .pointerInput(current.settings, current.locked) {
                        var verticalDelta = 0f
                        var initialValue = 0f
                        var targetRightSide = false
                        detectVerticalDragGestures(onVerticalDrag = { change, amount ->
                            change.consume()
                            if (verticalDelta == 0f) { targetRightSide = change.position.x > size.width * .82f; initialValue = if (targetRightSide) current.volume else current.brightness }
                            verticalDelta += amount
                            val fraction = (-verticalDelta / size.height).coerceIn(-.5f, .5f)
                            if (!current.locked && !targetRightSide && current.settings.edgeBrightnessGesture) vm.dispatch(PlayerEvent.SetBrightness((initialValue + fraction).coerceIn(.05f, 1f)))
                            else if (!current.locked && targetRightSide && current.settings.edgeVolumeGesture) vm.dispatch(PlayerEvent.SetVolume((initialValue + fraction).coerceIn(0f, 1f)))
                        }, onDragEnd = { verticalDelta = 0f })
                    }.pointerInput(current.settings, current.locked, current.positionMs, current.durationMs) {
                        var scrubStart = 0L
                        var scrubDelta = 0L
                        detectHorizontalDragGestures(onDragStart = { scrubStart = current.positionMs; scrubDelta = 0L }, onHorizontalDrag = { change, amount ->
                            change.consume(); scrubDelta += (amount / size.width.toFloat() * current.durationMs.toFloat()).toLong()
                            val target = (scrubStart + scrubDelta).coerceIn(0L, current.durationMs.coerceAtLeast(0L))
                            vm.dispatch(PlayerEvent.SeekTo(target)); vm.dispatch(PlayerEvent.Notify("${formatPlayerTime(target)}  (${if (scrubDelta >= 0) "+" else ""}${formatPlayerTime(scrubDelta.absoluteValue)})"))
                        })
                    }.pointerInput(current.settings, current.locked) {
                        detectTapGestures(onDoubleTap = { point ->
                            if (!current.locked && current.settings.doubleTapSeek) {
                                if (point.x in (size.width * .33f)..(size.width * .67f)) { vm.dispatch(PlayerEvent.TogglePlay); vm.dispatch(PlayerEvent.Notify(if (current.playing) "إيقاف مؤقت" else "تشغيل")) }
                                else vm.dispatch(PlayerEvent.SeekBy(if (point.x < size.width / 2) -current.settings.doubleTapSeekMs.toLong() else current.settings.doubleTapSeekMs.toLong()))
                            }
                        }, onLongPress = { if (!current.locked && current.settings.longPressSpeed) { gestureSpeed = true; vm.dispatch(PlayerEvent.SetSpeed(current.settings.longPressSpeedValue)) } }, onPress = {
                            val originalSpeed = current.speed
                            if (!current.locked) { try { awaitRelease() } finally { if (gestureSpeed) { gestureSpeed = false; vm.dispatch(PlayerEvent.SetSpeed(originalSpeed)) } } }
                        }, onTap = { if (locked) vm.dispatch(PlayerEvent.Unlock) else vm.dispatch(PlayerEvent.ToggleControls) })
                    })
                if (current.nightDim > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = current.nightDim)).alpha(if (current.settings.nightLayerEnabled) 1f else 0f))
                if (current.controlsVisible && !locked) PlayerControls(current, queue, vm, onBack, subtitlePicker, playerView)
                if (locked) IconButton({ vm.dispatch(PlayerEvent.Unlock) }, Modifier.align(Alignment.Center).background(PlayerBlack, RoundedCornerShape(50))) { Icon(Icons.Default.LockOpen, stringResource(R.string.player_unlock), tint = Color.White) }
                current.message?.let { Text(it, Modifier.align(Alignment.Center).background(PlayerBlack, RoundedCornerShape(8.dp)).padding(12.dp), color = Color.White) }
                if (gestureSpeed) Text("${current.settings.longPressSpeedValue}×", Modifier.align(Alignment.TopCenter).padding(top = 56.dp).background(PlayerBlack, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
private fun PlayerControls(s: PlayerUiState.Ready, queue: List<Video>, vm: PlayerViewModel, onBack: () -> Unit, subtitlePicker: androidx.activity.result.ActivityResultLauncher<Array<String>>, playerView: PlayerView?) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.fillMaxWidth().background(PlayerBlack)) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ vm.dispatch(PlayerEvent.Back); onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.player_back), tint = Color.White) }
                Text(s.title, Modifier.weight(1f), color = Color.White, maxLines = 1, fontWeight = FontWeight.Medium)
                IconButton({ vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.MENU)) }) { Icon(Icons.Default.MoreVert, stringResource(R.string.player_more), tint = Color.White) }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                item { Action("${s.speed}×", Icons.Default.Speed) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SPEED)) } }
                item { Action(stringResource(R.string.player_background), Icons.Default.Headphones, !s.settings.backgroundPlaybackEnabled) { vm.dispatch(PlayerEvent.ToggleBackground) } }
                item { Action(stringResource(R.string.player_mute), if (s.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, selected = s.muted) { vm.dispatch(PlayerEvent.ToggleMute) } }
                item { Action(stringResource(R.string.player_orientation), Icons.Default.ScreenRotation, !s.settings.orientationLockEnabled) { vm.dispatch(PlayerEvent.ToggleOrientation) } }
                item { Action(stringResource(R.string.player_mirror), Icons.Default.Flip, disabled = !s.settings.mirrorEnabled, selected = s.mirror) { vm.dispatch(PlayerEvent.SetMirror(!s.mirror)) } }
                item { Action(stringResource(R.string.player_equalizer), Icons.Default.Equalizer, selected = s.settings.audioEffectsEnabled) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.EQUALIZER)) } }
                item { Action(stringResource(R.string.player_pip), Icons.Default.PictureInPictureAlt, !s.settings.pipEnabled) { vm.dispatch(PlayerEvent.TogglePip) } }
                item { Action(stringResource(R.string.player_ab), Icons.Default.Repeat, disabled = !s.settings.abLoopEnabled, selected = s.loopA != null || s.loopB != null) { vm.dispatch(PlayerEvent.MarkLoop) } }
                item { Action(stringResource(R.string.player_night), Icons.Default.DarkMode, disabled = !s.settings.nightLayerEnabled, selected = s.nightDim > 0f) { vm.dispatch(PlayerEvent.SetNight(if (s.nightDim > 0f) 0f else s.settings.nightDimAmount)) } }
                item { Action(stringResource(R.string.player_cast), Icons.Default.Cast) { vm.dispatch(PlayerEvent.Cast) } }
                item { Action(stringResource(R.string.player_subtitles), Icons.Default.ClosedCaption) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SUBTITLES)) } }
                item { Action(stringResource(R.string.player_tracks), Icons.Default.Hd) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.TRACKS)) } }
                item { Action(stringResource(R.string.player_queue), Icons.Default.QueueMusic) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.QUEUE)) } }
                item { Action(stringResource(R.string.player_capture), Icons.Default.PhotoCamera, !s.settings.screenshotEnabled) { captureVideoFrame(context, vm, playerView, s.settings.screenshotEnabled) } }
            }
        }
        Column(Modifier.fillMaxWidth().background(PlayerBlack).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(formatPlayerTime(s.positionMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(value = if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { if (s.durationMs > 0) vm.dispatch(PlayerEvent.SeekTo((it * s.durationMs).toLong())) }, modifier = Modifier.weight(1f).semantics { contentDescription = context.getString(R.string.player_timeline) },
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFFF6D00), activeTrackColor = Color(0xFFFF6D00)))
                }
                Text(formatPlayerTime(s.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.ASPECT)) }) { Text(stringResource(R.string.player_aspect_short, s.aspectMode), color = Color.White) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ vm.dispatch(PlayerEvent.Previous) }) { Icon(Icons.Default.SkipPrevious, stringResource(R.string.player_previous), tint = Color.White) }
                    IconButton({ vm.dispatch(PlayerEvent.SeekBy(-s.settings.seekStepMs.toLong())) }) { Icon(Icons.Default.Replay10, stringResource(R.string.player_backward), tint = Color.White) }
                    IconButton({ vm.dispatch(PlayerEvent.TogglePlay) }) { Icon(if (s.playing) Icons.Default.PauseCircle else Icons.Default.PlayCircle, stringResource(R.string.player_play_pause), tint = Color.White, modifier = Modifier.size(44.dp)) }
                    IconButton({ vm.dispatch(PlayerEvent.SeekBy(s.settings.seekStepMs.toLong())) }) { Icon(Icons.Default.Forward10, stringResource(R.string.player_forward), tint = Color.White) }
                    IconButton({ vm.dispatch(PlayerEvent.Next) }) { Icon(Icons.Default.SkipNext, stringResource(R.string.player_next), tint = Color.White) }
                }
                IconButton({ vm.dispatch(PlayerEvent.Lock) }) { Icon(Icons.Default.Lock, stringResource(R.string.player_lock), tint = Color.White) }
            }
        }
    }
    if (s.sheet != null) ModalBottomSheet(onDismissRequest = { vm.dispatch(PlayerEvent.SetSheet(null)) }, containerColor = Color(0xFF231A35)) {
        PlayerSheetContent(s, queue, vm, subtitlePicker, playerView)
    }
}

@UnstableApi
@Composable
private fun PlayerSheetContent(s: PlayerUiState.Ready, queue: List<Video>, vm: PlayerViewModel, subtitlePicker: androidx.activity.result.ActivityResultLauncher<Array<String>>, playerView: PlayerView?) {
    val player = vm.mediaPlayer() ?: return
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Text(when (s.sheet) {
            PlayerSheet.MENU -> stringResource(R.string.player_menu)
            PlayerSheet.QUEUE -> stringResource(R.string.player_queue)
            PlayerSheet.SUBTITLES -> stringResource(R.string.player_subtitles)
            PlayerSheet.TRACKS -> stringResource(R.string.player_tracks)
            PlayerSheet.SPEED -> stringResource(R.string.player_speed)
            PlayerSheet.ASPECT -> stringResource(R.string.player_aspect)
            PlayerSheet.SETTINGS -> stringResource(R.string.player_settings)
            PlayerSheet.EQUALIZER -> stringResource(R.string.player_equalizer)
            PlayerSheet.FILE_INFO -> stringResource(R.string.player_file_info)
            null -> ""
        }, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 12.dp)) }
        when (s.sheet) {
            PlayerSheet.MENU -> {
                item { SheetAction(stringResource(R.string.player_file_info)) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.FILE_INFO)) } }
                item { SheetAction(stringResource(R.string.player_speed)) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SPEED)) } }
                item { SheetAction(stringResource(R.string.player_tracks)) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.TRACKS)) } }
                item { SheetAction(stringResource(R.string.player_repeat)) { vm.dispatch(PlayerEvent.ToggleRepeat) } }
                item { SheetAction(stringResource(R.string.player_settings)) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SETTINGS)) } }
                item { SheetAction(stringResource(R.string.player_queue)) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.QUEUE)) } }
            }
            PlayerSheet.FILE_INFO -> {
                item { Text(s.title, color = Color.White) }
                item { Text(s.uri.toString(), color = Color.LightGray) }
                item { Text(stringResource(R.string.player_duration, formatPlayerTime(s.durationMs)), color = Color.LightGray) }
            }
            PlayerSheet.QUEUE -> items(queue.size) { i ->
                val item = queue[i]; SheetAction(item.name, selected = item.uri == s.uri) { if (item.uri != s.uri) { vm.dispatch(PlayerEvent.Open(item.uri, item.name)); vm.dispatch(PlayerEvent.SetSheet(null)) } }
            }
            PlayerSheet.SUBTITLES -> {
                item { SheetAction(stringResource(R.string.player_subtitle_external)) { subtitlePicker.launch(arrayOf("application/x-subrip", "text/*", "application/octet-stream")) } }
                item { SheetAction(stringResource(R.string.player_subtitle_off)) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build(); vm.dispatch(PlayerEvent.SetSheet(null)) } }
                item { Text(stringResource(R.string.player_subtitle_track_hint), color = Color.LightGray, modifier = Modifier.padding(vertical = 8.dp)) }
            }
            PlayerSheet.TRACKS -> {
                item { SheetAction(stringResource(R.string.player_video_auto)) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build(); vm.dispatch(PlayerEvent.SetSheet(null)) } }
                item { listOf(1080, 720, 480, 360).forEach { size -> SheetAction("${size}p") { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, size).setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build(); vm.dispatch(PlayerEvent.SetSheet(null)) } } }
                item { SheetAction(stringResource(R.string.player_audio_track)) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build() } }
                item { Text(stringResource(R.string.player_tracks_local_hint), color = Color.LightGray) }
            }
            PlayerSheet.SPEED -> item { Column { listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f).forEach { v -> SheetAction("${v}×", selected = s.speed == v) { vm.dispatch(PlayerEvent.SetSpeed(v)); vm.dispatch(PlayerEvent.SetSheet(null)) } } } }
            PlayerSheet.ASPECT -> item { Column { listOf("fit", "fill", "zoom").forEach { mode -> SheetAction(stringResource(when (mode) { "fit" -> R.string.player_aspect_fit; "fill" -> R.string.player_aspect_fill; else -> R.string.player_aspect_zoom }), selected = s.aspectMode == mode) { vm.dispatch(PlayerEvent.SetAspect(mode)); vm.dispatch(PlayerEvent.SetSheet(null)) } } } }
            PlayerSheet.SETTINGS -> item { Column {
                var confirmReset by remember { mutableStateOf(false) }
                var timeout by remember(s.settings.controlsTimeoutMs) { mutableFloatStateOf(s.settings.controlsTimeoutMs.toFloat()) }
                var doubleTap by remember(s.settings.doubleTapSeekMs) { mutableFloatStateOf(s.settings.doubleTapSeekMs.toFloat()) }
                var pressSpeed by remember(s.settings.longPressSpeedValue) { mutableFloatStateOf(s.settings.longPressSpeedValue) }
                var seekStep by remember(s.settings.seekStepMs) { mutableFloatStateOf(s.settings.seekStepMs.toFloat()) }
                var nightLevel by remember(s.settings.nightDimAmount) { mutableFloatStateOf(s.settings.nightDimAmount) }
                SettingRow(stringResource(R.string.player_setting_autohide), s.settings.autoHideControls) { vm.dispatch(PlayerEvent.ToggleSetting("autoHideControls", it)) }
                SettingRow(stringResource(R.string.player_setting_doubletap), s.settings.doubleTapSeek) { vm.dispatch(PlayerEvent.ToggleSetting("doubleTapSeek", it)) }
                SettingRow(stringResource(R.string.player_setting_volume), s.settings.edgeVolumeGesture) { vm.dispatch(PlayerEvent.ToggleSetting("edgeVolumeGesture", it)) }
                SettingRow(stringResource(R.string.player_setting_brightness), s.settings.edgeBrightnessGesture) { vm.dispatch(PlayerEvent.ToggleSetting("edgeBrightnessGesture", it)) }
                SettingRow(stringResource(R.string.player_setting_longpress), s.settings.longPressSpeed) { vm.dispatch(PlayerEvent.ToggleSetting("longPressSpeed", it)) }
                SettingRow(stringResource(R.string.player_setting_resume), s.settings.rememberPosition) { vm.dispatch(PlayerEvent.ToggleSetting("rememberPosition", it)) }
                SettingRow(stringResource(R.string.player_setting_remember_brightness), s.settings.rememberBrightness) { vm.dispatch(PlayerEvent.ToggleSetting("rememberBrightness", it)) }
                SettingRow(stringResource(R.string.player_setting_speed), s.settings.rememberSpeed) { vm.dispatch(PlayerEvent.ToggleSetting("rememberSpeed", it)) }
                SettingRow(stringResource(R.string.player_setting_aspect), s.settings.rememberAspect) { vm.dispatch(PlayerEvent.ToggleSetting("rememberAspect", it)) }
                SettingRow(stringResource(R.string.player_setting_mirror), s.settings.mirrorEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("mirrorEnabled", it)); vm.dispatch(PlayerEvent.SetMirror(it)) }
                SettingRow(stringResource(R.string.player_setting_orientation), s.settings.orientationLockEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("orientationLockEnabled", it)) }
                SettingRow(stringResource(R.string.player_setting_background), s.settings.backgroundPlaybackEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("backgroundPlaybackEnabled", it)) }
                SettingRow(stringResource(R.string.player_setting_pip), s.settings.pipEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("pipEnabled", it)) }
                SettingRow(stringResource(R.string.player_setting_ab), s.settings.abLoopEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("abLoopEnabled", it)) }
                SettingRow(stringResource(R.string.player_setting_night), s.settings.nightLayerEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("nightLayerEnabled", it)); if (!it) vm.dispatch(PlayerEvent.SetNight(0f)) }
                Text(stringResource(R.string.player_setting_night_level, (nightLevel * 100).roundToInt()), color = Color.White)
                Slider(value = nightLevel, onValueChange = { nightLevel = it }, onValueChangeFinished = { vm.dispatch(PlayerEvent.SetNightDimAmount(nightLevel)) }, valueRange = .1f..0.7f, steps = 5)
                SettingRow(stringResource(R.string.player_setting_capture), s.settings.screenshotEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("screenshotEnabled", it)) }
                SettingRow(stringResource(R.string.player_setting_audio), s.settings.audioEffectsEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("audioEffectsEnabled", it)) }
                SettingRow(stringResource(R.string.player_setting_repeat), s.settings.repeatEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("repeatEnabled", it)) }
                Text(stringResource(R.string.player_setting_timeout, s.settings.controlsTimeoutMs / 1000), color = Color.White)
                Slider(value = timeout, onValueChange = { timeout = it }, onValueChangeFinished = { vm.dispatch(PlayerEvent.SetTimeout(timeout.roundToInt())) }, valueRange = 1_000f..15_000f, steps = 13)
                Text(stringResource(R.string.player_setting_seek_interval, s.settings.doubleTapSeekMs / 1000), color = Color.White)
                Slider(value = doubleTap, onValueChange = { doubleTap = it }, onValueChangeFinished = { vm.dispatch(PlayerEvent.SetDoubleTapInterval(doubleTap.roundToInt())) }, valueRange = 1_000f..60_000f, steps = 58)
                Text(stringResource(R.string.player_setting_press_speed, s.settings.longPressSpeedValue), color = Color.White)
                Slider(value = pressSpeed, onValueChange = { pressSpeed = it }, onValueChangeFinished = { vm.dispatch(PlayerEvent.SetLongPressSpeed(pressSpeed)) }, valueRange = 2f..3f, steps = 10)
                Text(stringResource(R.string.player_setting_seek_step, (seekStep / 1000).roundToInt()), color = Color.White)
                Slider(value = seekStep, onValueChange = { seekStep = it }, onValueChangeFinished = { vm.dispatch(PlayerEvent.SetSeekStep(seekStep.roundToInt())) }, valueRange = 1_000f..60_000f, steps = 58)
                TextButton({ confirmReset = true }) { Text(stringResource(R.string.player_reset_settings)) }
                if (confirmReset) AlertDialog(
                    onDismissRequest = { confirmReset = false },
                    title = { Text(stringResource(R.string.player_reset_title)) },
                    text = { Text(stringResource(R.string.player_reset_confirm)) },
                    confirmButton = { TextButton({ confirmReset = false; vm.dispatch(PlayerEvent.ResetSettings) }) { Text(stringResource(R.string.player_confirm)) } },
                    dismissButton = { TextButton({ confirmReset = false }) { Text(stringResource(R.string.player_cancel)) } }
                )
            } }
            PlayerSheet.EQUALIZER -> item {
                val bands = vm.equalizerBands()
                Text(if (!s.settings.audioEffectsEnabled) stringResource(R.string.player_audio_effects_disabled) else if (bands.isEmpty()) stringResource(R.string.player_audio_effects_unavailable) else stringResource(R.string.player_audio_effects_active), color = Color.White)
                SettingRow(stringResource(R.string.player_setting_audio), s.settings.audioEffectsEnabled) { vm.dispatch(PlayerEvent.ToggleSetting("audioEffectsEnabled", it)) }
                if (s.settings.audioEffectsEnabled) bands.forEach { band ->
                    var level by remember(band.index) { mutableFloatStateOf(band.level.toFloat()) }
                    Text("${band.centerKhz} kHz", color = Color.White)
                    Slider(value = level, onValueChange = { level = it; vm.dispatch(PlayerEvent.SetEqualizerBand(band.index, it.roundToInt().toShort())) }, valueRange = band.min.toFloat()..band.max.toFloat())
                }
            }
            null -> Unit
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable private fun PermissionNotice(rationale: Boolean, openSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(if (rationale) stringResource(R.string.player_permission_rationale) else stringResource(R.string.player_permission_required), color = Color.White)
        Button(onClick = openSettings, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.player_permission_open_settings)) }
    }
}
@Composable private fun Action(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, disabled: Boolean = false, selected: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = !disabled, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp)) {
        val tint = if (disabled) Color.Gray else if (selected) Color(0xFFFF8A00) else Color.White
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp)); Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
    }
}
@Composable private fun SheetAction(label: String, selected: Boolean = false, onClick: () -> Unit) { TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label, color = if (selected) Color(0xFFFF8A00) else Color.White, modifier = Modifier.fillMaxWidth()) } }
@Composable private fun SettingRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(label, color = Color.White, modifier = Modifier.weight(1f)); Switch(checked, onChange) } }
private fun formatPlayerTime(ms: Long): String { val safe = ms.coerceAtLeast(0) / 1000; return if (safe >= 3600) "%d:%02d:%02d".format(safe / 3600, (safe % 3600) / 60, safe % 60) else "%d:%02d".format(safe / 60, safe % 60) }

@UnstableApi
private fun captureVideoFrame(context: Context, vm: PlayerViewModel, playerView: PlayerView?, enabled: Boolean) {
    if (!enabled) { vm.feedbackForUi(context.getString(R.string.player_disabled)); return }
    if (Build.VERSION.SDK_INT < 29) { vm.feedbackForUi(context.getString(R.string.player_capture_os_fallback)); return }
    val activity = context as? android.app.Activity
    if (activity == null || activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) {
        vm.feedbackForUi(context.getString(R.string.player_capture_os_fallback)); return
    }
    val surface = playerView?.videoSurfaceView as? SurfaceView
    if (surface == null || !surface.holder.surface.isValid || surface.width <= 0 || surface.height <= 0) {
        vm.feedbackForUi(context.getString(R.string.player_capture_os_fallback)); return
    }
    val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
    PixelCopy.request(surface, bitmap, { result ->
        if (result != PixelCopy.SUCCESS) { bitmap.recycle(); vm.feedbackForUi(context.getString(R.string.player_capture_os_fallback)); return@request }
        CoroutineScope(Dispatchers.IO).launch {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "NovaPlayer-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NovaPlayer")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = runCatching { context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            val success = uri != null && runCatching {
                context.contentResolver.openOutputStream(uri)?.use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) } ?: error("no output stream")
                context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }.isSuccess
            if (!success && uri != null) runCatching { context.contentResolver.delete(uri, null, null) }
            bitmap.recycle()
            vm.feedbackForUi(context.getString(if (success) R.string.player_capture_saved else R.string.player_capture_os_fallback))
        }
    }, Handler(Looper.getMainLooper()))
}

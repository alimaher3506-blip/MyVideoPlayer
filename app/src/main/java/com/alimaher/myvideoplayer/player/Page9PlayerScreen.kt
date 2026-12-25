package com.alimaher.myvideoplayer.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.alimaher.myvideoplayer.Video
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
        val oldNav = window?.navigationBarColor
        val oldBrightness = window?.attributes?.screenBrightness
        val oldOrientation = activity?.requestedOrientation
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) vm.stopForLifecycle()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, true)
                WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
                if (oldStatus != null) window.statusBarColor = oldStatus
                if (oldNav != null) window.navigationBarColor = oldNav
                if (oldBrightness != null) window.attributes = window.attributes.apply { screenBrightness = oldBrightness }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (activity != null && oldOrientation != null) activity.requestedOrientation = oldOrientation
        }
    }

    val state by vm.state.collectAsStateWithLifecycle()
    var gestureSpeed by remember { mutableStateOf(false) }
    var activeSideOsd by remember { mutableStateOf<String?>(null) }
    var osdTrigger by remember { mutableIntStateOf(0) }
    var seekDirection by remember { mutableIntStateOf(0) }
    var seekTrigger by remember { mutableIntStateOf(0) }
    var playPulse by remember { mutableIntStateOf(0) }
    var showPlayPulse by remember { mutableStateOf(false) }
    var autoRotated by remember(video.uri) { mutableStateOf(false) }

    LaunchedEffect(osdTrigger) {
        if (activeSideOsd != null) {
            delay(850)
            activeSideOsd = null
        }
    }

    LaunchedEffect(seekTrigger) {
        if (seekDirection != 0) {
            delay(450)
            seekDirection = 0
        }
    }

    LaunchedEffect(playPulse) {
        if (showPlayPulse) {
            delay(160)
            showPlayPulse = false
        }
    }

    LaunchedEffect(video.uri, queue) {
        vm.dispatch(PlayerEvent.SetQueue(queue, video.uri.toString()))
        vm.dispatch(PlayerEvent.Open(video.uri, video.name))
    }

    BackHandler(enabled = true) { vm.dispatch(PlayerEvent.Back); onBack() }

    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                is PlayerEffect.Toast -> android.widget.Toast.makeText(context, effect.text, android.widget.Toast.LENGTH_SHORT).show()
                PlayerEffect.MoveToBackground -> activity?.moveTaskToBack(true)
                is PlayerEffect.SetOrientation -> activity?.requestedOrientation = when (effect.mode) {
                    1 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    2 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                }
                is PlayerEffect.SetWindowBrightness -> activity?.window?.attributes?.let { attrs -> attrs.screenBrightness = effect.value; activity.window.attributes = attrs }
                is PlayerEffect.SetSystemVolume -> {
                    val audio = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                    val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                    if (!audio.isVolumeFixed) runCatching { audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (effect.value * max).roundToInt(), 0) }
                }
                else -> Unit
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val current = state) {
            PlayerUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.primary)
            PlayerUiState.Empty -> Text("لا يوجد فيديو", Modifier.align(Alignment.Center), color = Color.White)
            is PlayerUiState.PermissionRequired -> Text("يرجى منح إذن الوصول للفيديو", Modifier.align(Alignment.Center), color = Color.White)
            is PlayerUiState.Error -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(current.message, color = Color.White)
                Button({ vm.dispatch(PlayerEvent.Retry) }) { Text("إعادة المحاولة") }
            }
            is PlayerUiState.Ready -> {
                val mediaPlayer = vm.mediaPlayer()
                DisposableEffect(mediaPlayer) {
                    val sizeListener = object : Player.Listener {
                        override fun onVideoSizeChanged(videoSize: VideoSize) {
                            if (!autoRotated && videoSize.width > 0 && videoSize.height > 0) {
                                autoRotated = true
                                if (videoSize.width > videoSize.height) {
                                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                }
                            }
                        }
                    }
                    mediaPlayer?.addListener(sizeListener)
                    onDispose { mediaPlayer?.removeListener(sizeListener) }
                }

                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = mediaPlayer
                            useController = false
                            resizeMode = when (current.aspectMode) {
                                "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        }
                    },
                    update = { view ->
                        view.player = mediaPlayer
                        view.resizeMode = when (current.aspectMode) {
                            "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(current.settings, current.locked) {
                            var verticalDelta = 0f
                            var initialValue = 0f
                            var isRightHalf = false
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    verticalDelta = 0f
                                    isRightHalf = offset.x > size.width * 0.5f
                                    initialValue = if (isRightHalf) current.volume else current.brightness
                                },
                                onVerticalDrag = { change, amount ->
                                    change.consume()
                                    verticalDelta += amount
                                    val fraction = -verticalDelta / (size.height * 0.65f)
                                    if (!current.locked && !isRightHalf && current.settings.edgeBrightnessGesture) {
                                        val next = (initialValue + fraction).coerceIn(0.02f, 1f)
                                        vm.dispatch(PlayerEvent.SetBrightness(next))
                                        activeSideOsd = "BRIGHTNESS"
                                        osdTrigger++
                                    } else if (!current.locked && isRightHalf && current.settings.edgeVolumeGesture) {
                                        val next = (initialValue + fraction).coerceIn(0f, 1f)
                                        vm.dispatch(PlayerEvent.SetVolume(next))
                                        activeSideOsd = "VOLUME"
                                        osdTrigger++
                                    }
                                }
                            )
                        }
                        .pointerInput(current.settings, current.locked) {
                            detectTapGestures(
                                onDoubleTap = { point ->
                                    if (!current.locked && current.settings.doubleTapSeek) {
                                        if (point.x in (size.width * 0.35f)..(size.width * 0.65f)) {
                                            vm.dispatch(PlayerEvent.TogglePlay)
                                            showPlayPulse = true
                                            playPulse++
                                        } else if (point.x < size.width * 0.35f) {
                                            seekDirection = -1
                                            seekTrigger++
                                            vm.dispatch(PlayerEvent.SeekBy(-10_000L))
                                        } else {
                                            seekDirection = 1
                                            seekTrigger++
                                            vm.dispatch(PlayerEvent.SeekBy(10_000L))
                                        }
                                    }
                                },
                                onLongPress = {
                                    if (!current.locked && current.settings.longPressSpeed) {
                                        gestureSpeed = true
                                        vm.dispatch(PlayerEvent.SetSpeed(current.settings.longPressSpeedValue))
                                    }
                                },
                                onPress = {
                                    val prevSpeed = current.speed
                                    if (!current.locked) {
                                        try { awaitRelease() } finally {
                                            if (gestureSpeed) {
                                                gestureSpeed = false
                                                vm.dispatch(PlayerEvent.SetSpeed(prevSpeed))
                                            }
                                        }
                                    }
                                },
                                onTap = {
                                    if (current.locked) vm.dispatch(PlayerEvent.Unlock)
                                    else vm.dispatch(PlayerEvent.ToggleControls)
                                }
                            )
                        }
                )

                if (activeSideOsd == "BRIGHTNESS") {
                    SideVerticalBar(
                        icon = Icons.Default.BrightnessHigh,
                        progress = current.brightness,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp)
                    )
                }
                if (activeSideOsd == "VOLUME") {
                    SideVerticalBar(
                        icon = Icons.Default.VolumeUp,
                        progress = current.volume,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp)
                    )
                }

                Box(
                    Modifier.align(Alignment.CenterStart).padding(start = 14.dp).size(40.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color(0x73000000))
                        .clickable { vm.dispatch(PlayerEvent.CaptureFrame) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PhotoCamera, "التقاط صورة", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                AnimatedVisibility(
                    visible = seekDirection != 0,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(if (seekDirection < 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 35.dp)
                ) {
                    Column(
                        Modifier.size(64.dp).background(Color(0x80000000), CircleShape),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            if (seekDirection < 0) Icons.Default.Replay10 else Icons.Default.Forward10,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(if (seekDirection < 0) "-10s" else "+10s", color = Color.White, fontSize = 11.sp)
                    }
                }

                AnimatedVisibility(
                    visible = showPlayPulse,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(Modifier.size(56.dp).background(Color(0x80000000), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(
                            if (current.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = current.controlsVisible && !current.locked,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    XPlayerControls(current, queue, vm, onBack)
                }

                if (current.locked) {
                    IconButton(
                        onClick = { vm.dispatch(PlayerEvent.Unlock) },
                        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).background(Color.Black.copy(0.65f), CircleShape)
                    ) {
                        Icon(Icons.Default.LockOpen, "فتح القفل", tint = MaterialTheme.colorScheme.primary)
                    }
                }

                if (gestureSpeed) {
                    Text(
                        text = "سرعة ${current.settings.longPressSpeedValue}× >>",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp).background(Color.Black.copy(0.75f), RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun SideVerticalBar(icon: ImageVector, progress: Float, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(38.dp).height(165.dp).clip(RoundedCornerShape(19.dp)).background(Color.Black.copy(0.75f)).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Box(Modifier.width(5.dp).height(95.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(0.25f))) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(progress.coerceIn(0f, 1f)).align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.primary))
        }
        Text("${(progress * 100).roundToInt()}%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XPlayerControls(s: PlayerUiState.Ready, queue: List<Video>, vm: PlayerViewModel, onBack: () -> Unit) {
    var toolsExpanded by remember { mutableStateOf(false) }
    var showSpeedDrawer by remember { mutableStateOf(false) }
    var backgroundActive by remember { mutableStateOf(false) }
    var clockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            clockTick = System.currentTimeMillis()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(110.dp)
                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(130.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
        )

        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(52.dp)
                .padding(start = 12.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIcon(Icons.Default.ArrowBack, 22, "رجوع", Modifier.clickable { vm.dispatch(PlayerEvent.Back); onBack() })
            Spacer(Modifier.width(8.dp))
            Text(
                s.title,
                Modifier.weight(1f),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (s.settings.showRemainingTime || s.settings.showLiveClock) {
                Spacer(Modifier.width(8.dp))
                val remaining = if (s.settings.showRemainingTime) "-${formatTime((s.durationMs - s.positionMs).coerceAtLeast(0L))}" else ""
                val clock = if (s.settings.showLiveClock) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(clockTick)) else ""
                Text(
                    listOf(remaining, clock).filter(String::isNotEmpty).joinToString("  "),
                    color = Color(0xD9FFFFFF),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(10.dp))
            PlayerIcon(Icons.Default.PlaylistPlay, 24, "قائمة التشغيل", Modifier.clickable { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.QUEUE)) })
            Spacer(Modifier.width(4.dp))
            PlayerIcon(Icons.Default.MoreVert, 22, "المزيد", Modifier.clickable { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.MENU)) })
        }

        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolCircle(onClick = { toolsExpanded = !toolsExpanded }) {
                Icon(if (toolsExpanded) Icons.Default.ChevronLeft else Icons.Default.ChevronRight, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            ToolCircle(onClick = { showSpeedDrawer = true }) {
                Text(speedLabel(s.speed), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            ToolCircle(onClick = { backgroundActive = true; vm.dispatch(PlayerEvent.ToggleBackground) }) {
                Icon(Icons.Default.Headphones, null, tint = if (backgroundActive) Color(0xFFFF6D00) else Color.White, modifier = Modifier.size(19.dp))
            }
            ToolCircle(onClick = { vm.dispatch(PlayerEvent.ToggleMute) }) {
                Icon(if (s.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, tint = Color.White, modifier = Modifier.size(19.dp))
            }
            ToolCircle(onClick = { vm.dispatch(PlayerEvent.ToggleOrientation) }) {
                val orientationIcon = when (s.orientationMode) {
                    1 -> Icons.Default.ScreenLockLandscape
                    2 -> Icons.Default.ScreenLockPortrait
                    else -> Icons.Default.ScreenRotation
                }
                Icon(orientationIcon, null, tint = Color.White, modifier = Modifier.size(19.dp))
            }
            AnimatedVisibility(visible = toolsExpanded) {
                ToolCircle(onClick = { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SLEEP)) }) {
                    Icon(Icons.Default.Timer, null, tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTime(s.positionMs), Modifier.width(46.dp), color = Color.White, fontSize = 12.sp, maxLines = 1)
                CanvasSeekBar(
                    progress = if (s.durationMs > 0L) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f,
                    onSeek = { fraction -> if (s.durationMs > 0L) vm.dispatch(PlayerEvent.SeekTo((fraction * s.durationMs).toLong())) },
                    modifier = Modifier.weight(1f).height(28.dp)
                )
                Text(
                    "-${formatTime((s.durationMs - s.positionMs).coerceAtLeast(0L))}",
                    Modifier.width(52.dp),
                    color = Color.White,
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerIcon(Icons.Default.AspectRatio, 22, "نسبة العرض", Modifier.clickable {
                    val next = when (s.aspectMode) { "fit" -> "fill"; "fill" -> "zoom"; else -> "fit" }
                    vm.dispatch(PlayerEvent.SetAspect(next))
                })
                Spacer(Modifier.width(12.dp))
                Text(
                    "السرعة",
                    Modifier.clickable { showSpeedDrawer = true },
                    color = Color(0xE6FFFFFF),
                    fontSize = 13.sp
                )
                Spacer(Modifier.weight(1f))
                PlayerIcon(Icons.Default.Replay10, 26, "رجوع 10 ثوانٍ", Modifier.clickable { vm.dispatch(PlayerEvent.SeekBy(-10_000L)) })
                Spacer(Modifier.width(14.dp))
                PlayerIcon(Icons.Default.SkipPrevious, 28, "السابق", Modifier.clickable { vm.dispatch(PlayerEvent.Previous) })
                Spacer(Modifier.width(18.dp))
                Box(
                    Modifier.size(50.dp).border(BorderStroke(1.5.dp, Color.White), CircleShape)
                        .background(Color.Transparent, CircleShape).clickable { vm.dispatch(PlayerEvent.TogglePlay) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (s.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "تشغيل أو إيقاف", tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(18.dp))
                PlayerIcon(Icons.Default.SkipNext, 28, "التالي", Modifier.clickable { vm.dispatch(PlayerEvent.Next) })
                Spacer(Modifier.width(14.dp))
                PlayerIcon(Icons.Default.Forward10, 26, "تقديم 10 ثوانٍ", Modifier.clickable { vm.dispatch(PlayerEvent.SeekBy(10_000L)) })
                Spacer(Modifier.weight(1f))
                PlayerIcon(Icons.Default.LockOpen, 22, "قفل", Modifier.clickable { vm.dispatch(PlayerEvent.Lock) })
            }
        }

        AnimatedVisibility(
            visible = showSpeedDrawer,
            enter = slideInHorizontally { -it } + fadeIn(tween(180)),
            exit = slideOutHorizontally { -it } + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Column(
                Modifier.fillMaxHeight().width(300.dp).background(Color(0xD9000000))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth().clickable { showSpeedDrawer = false }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("السرعة", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(18.dp))
                Text(String.format(Locale.US, "%.2fx", s.speed), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = s.speed.coerceIn(0.25f, 3f),
                    onValueChange = { vm.dispatch(PlayerEvent.SetSpeed(it)) },
                    valueRange = 0.25f..3.0f,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0.25", color = Color.White, fontSize = 11.sp)
                    Text("3.0", color = Color.White, fontSize = 11.sp)
                }
                Spacer(Modifier.height(18.dp))
                listOf(listOf(0.25f, 0.5f, 1f, 1.25f), listOf(1.5f, 2f, 2.5f, 3f)).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { speed ->
                            val label = "${speedLabel(speed).dropLast(1)}x"
                            Box(
                                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(18.dp))
                                    .background(if (s.speed == speed) Color(0xFF8E54E9) else Color(0x2EFFFFFF))
                                    .clickable { vm.dispatch(PlayerEvent.SetSpeed(speed)) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    if (row.first() != 1.5f) Spacer(Modifier.height(10.dp))
                }
            }
        }
    }

    PlayerSheets(s, queue, vm)
}

@Composable
private fun ToolCircle(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(Color(0x73000000)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun PlayerIcon(icon: ImageVector, size: Int, description: String?, modifier: Modifier = Modifier) {
    Box(modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun CanvasSeekBar(progress: Float, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    Canvas(
        modifier.pointerInput(Unit) {
            detectTapGestures { offset ->
                onSeek((offset.x / size.width).coerceIn(0f, 1f))
            }
        }.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { offset -> onSeek((offset.x / size.width).coerceIn(0f, 1f)) },
                onDrag = { change, _ ->
                    onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                    change.consume()
                }
            )
        },
        onDraw = {
            val inset = 7.dp.toPx()
            val start = inset
            val end = size.width - inset
            val centerY = size.height / 2f
            val thumbX = start + (end - start) * progress
            drawLine(Color(0x4DFFFFFF), Offset(start, centerY), Offset(end, centerY), 3.dp.toPx())
            drawLine(Color(0xFF9C6ADE), Offset(start, centerY), Offset(thumbX, centerY), 3.dp.toPx())
            drawCircle(Color.White, 7.dp.toPx(), Offset(thumbX, centerY))
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheets(s: PlayerUiState.Ready, queue: List<Video>, vm: PlayerViewModel) {
    val sheet = s.sheet ?: return
    ModalBottomSheet(
        onDismissRequest = { vm.dispatch(PlayerEvent.SetSheet(null)) },
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            when (sheet) {
                PlayerSheet.SLEEP -> {
                    Text("مؤقت النوم", color = Color.White, fontWeight = FontWeight.Bold)
                    listOf(0L to "إيقاف", 15L to "15 دقيقة", 30L to "30 دقيقة", 45L to "45 دقيقة", 60L to "60 دقيقة").forEach { (minutes, label) ->
                        TextButton({ vm.dispatch(PlayerEvent.SetSleepTimer(minutes * 60_000L)); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                            Text(label, color = Color.White, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                PlayerSheet.QUEUE -> {
                    Text("قائمة التشغيل", color = Color.White, fontWeight = FontWeight.Bold)
                    queue.forEach { video ->
                        TextButton({ vm.dispatch(PlayerEvent.Open(video.uri, video.name)); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                            Text(video.name, color = if (video.uri == s.uri) Color(0xFF9C6ADE) else Color.White, maxLines = 1, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                PlayerSheet.MENU -> {
                    Text("إجراءات الفيديو", color = Color.White, fontWeight = FontWeight.Bold)
                    listOf("مشاركة", "إعادة التسمية", "حذف", "الخصائص").forEach { action ->
                        TextButton({
                            vm.dispatch(PlayerEvent.Notify(action))
                            vm.dispatch(PlayerEvent.SetSheet(null))
                        }, Modifier.fillMaxWidth()) { Text(action, color = Color.White, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                else -> Unit
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}X" else "${speed.toString().trimEnd('0').trimEnd('.')}X"

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
private fun LegacyXPlayerControls(s: PlayerUiState.Ready, queue: List<Video>, vm: PlayerViewModel, onBack: () -> Unit) {
    var toolsExpanded by remember { mutableStateOf(false) }
    var clockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val accent = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val actionScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            clockTick = System.currentTimeMillis()
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(0.85f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ vm.dispatch(PlayerEvent.Back); onBack() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Text(s.title, Modifier.weight(1f).padding(horizontal = 6.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.settings.showRemainingTime) {
                    Text("-${formatTime((s.durationMs - s.positionMs).coerceAtLeast(0L))}", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
                }
                if (s.settings.showLiveClock) {
                    Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(clockTick)), color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
                }
                IconButton({ vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.QUEUE)) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.PlaylistPlay, "قائمة التشغيل", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                IconButton({ vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.MENU)) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.MoreVert, "المزيد", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircleTool("${s.speed}×", Icons.Default.Speed, false) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SPEED)) }
                CircleTool("خلفية", Icons.Default.Headphones, false) { vm.dispatch(PlayerEvent.ToggleBackground) }
                CircleTool("كتم", if (s.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, s.muted) { vm.dispatch(PlayerEvent.ToggleMute) }
                CircleTool("مؤقت", Icons.Default.Timer, s.sleepTimerRemainingMs != null) { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.SLEEP)) }
                IconButton(
                    onClick = { toolsExpanded = !toolsExpanded },
                    modifier = Modifier.size(30.dp).background(Color.White.copy(0.15f), CircleShape)
                ) {
                    Icon(if (toolsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            if (toolsExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircleTool("تدوير", Icons.Default.ScreenRotation, s.orientationLocked) { vm.dispatch(PlayerEvent.ToggleOrientation) }
                    CircleTool("ليلي", Icons.Default.DarkMode, s.nightDim > 0f) { vm.dispatch(PlayerEvent.SetNight(if (s.nightDim > 0f) 0f else s.settings.nightDimAmount)) }
                    CircleTool("نافذة", Icons.Default.PictureInPictureAlt, false) { vm.dispatch(PlayerEvent.TogglePip) }
                    CircleTool("تكرار", Icons.Default.Repeat, s.settings.repeatEnabled) { vm.dispatch(PlayerEvent.ToggleRepeat) }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(0.88f))))
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(s.positionMs), color = Color.White, fontSize = 11.sp)
                    Slider(
                        value = if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { if (s.durationMs > 0) vm.dispatch(PlayerEvent.SeekTo((it * s.durationMs).toLong())) },
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp).height(24.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = accent,
                            activeTrackColor = accent,
                            inactiveTrackColor = Color.White.copy(0.3f)
                        )
                    )
                    Text(formatTime(s.durationMs), color = Color.White, fontSize = 11.sp)
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton({
                    val next = when (s.aspectMode) { "fit" -> "fill"; "fill" -> "zoom"; else -> "fit" }
                    vm.dispatch(PlayerEvent.SetAspect(next))
                }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.AspectRatio, "نسبة العرض", tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ vm.dispatch(PlayerEvent.Previous) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                    IconButton({ vm.dispatch(PlayerEvent.SeekBy(-s.settings.seekStepMs.toLong())) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Replay10, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                    IconButton({ vm.dispatch(PlayerEvent.TogglePlay) }, modifier = Modifier.size(56.dp).border(2.dp, Color.White, CircleShape)) {
                        Icon(if (s.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "تشغيل أو إيقاف", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    IconButton({ vm.dispatch(PlayerEvent.SeekBy(s.settings.seekStepMs.toLong())) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Forward10, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                    IconButton({ vm.dispatch(PlayerEvent.Next) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.SkipNext, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                }
                IconButton({ vm.dispatch(PlayerEvent.Lock) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Lock, "قفل", tint = Color.White, modifier = Modifier.size(21.dp))
                }
            }
        }
    }

    if (s.sheet != null) {
        ModalBottomSheet(onDismissRequest = { vm.dispatch(PlayerEvent.SetSheet(null)) }, containerColor = MaterialTheme.colorScheme.surface) {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
                when (s.sheet) {
                    PlayerSheet.SPEED -> item {
                        Text("سرعة التشغيل", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f).forEach { v ->
                            TextButton({ vm.dispatch(PlayerEvent.SetSpeed(v)); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                                Text("${v}×", color = if (s.speed == v) accent else Color.White, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    PlayerSheet.SLEEP -> item {
                        Text("مؤقت النوم", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                        listOf(0L to "إيقاف", 15L to "15 دقيقة", 30L to "30 دقيقة", 45L to "45 دقيقة", 60L to "60 دقيقة").forEach { (minutes, label) ->
                            TextButton({ vm.dispatch(PlayerEvent.SetSleepTimer(minutes * 60_000L)); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                                Text(label, color = Color.White, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        TextButton({ vm.dispatch(PlayerEvent.SetSleepTimer((s.durationMs - s.positionMs).coerceAtLeast(0L))); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                            Text("نهاية الفيديو الحالي", color = Color.White, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    PlayerSheet.MENU -> item {
                        Text("إجراءات الفيديو", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                        listOf("تحويل إلى MP3 / استخراج الصوت", "إضافة إلى قائمة التشغيل", "مشاركة", "إعادة التسمية", "حذف", "الخصائص").forEach { action ->
                            TextButton({
                                if (action == "مشاركة") {
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "video/*"; putExtra(android.content.Intent.EXTRA_STREAM, s.uri) }
                                    context.startActivity(android.content.Intent.createChooser(intent, "مشاركة"))
                                } else if (action.startsWith("تحويل")) {
                                    actionScope.launch {
                                        com.alimaher.myvideoplayer.extractAudioToNovaMusic(context, s.uri, s.title)
                                            .onSuccess { android.widget.Toast.makeText(context, "تم حفظ الصوت في Music/NovaPlayer", android.widget.Toast.LENGTH_LONG).show() }
                                            .onFailure { android.widget.Toast.makeText(context, "تعذر استخراج الصوت: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
                                    }
                                } else if (action == "حذف") {
                                    context.contentResolver.delete(s.uri, null, null)
                                } else {
                                    android.widget.Toast.makeText(context, action, android.widget.Toast.LENGTH_SHORT).show()
                                }
                                vm.dispatch(PlayerEvent.SetSheet(null))
                            }, Modifier.fillMaxWidth()) { Text(action, color = Color.White, modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                    PlayerSheet.QUEUE -> item {
                        Text("قائمة التشغيل", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                        queue.forEach { vid ->
                            TextButton({ vm.dispatch(PlayerEvent.Open(vid.uri, vid.name)); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                                Text(vid.name, color = if (vid.uri == s.uri) accent else Color.White, maxLines = 1, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    else -> item { Text("لا توجد خيارات إضافية", color = Color.White) }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun CircleTool(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else Color.White
    Box(
        modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick)
            .background(Color.White.copy(0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(19.dp))
    }
}

private fun formatTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0) / 1000
    return if (safe >= 3600) "%d:%02d:%02d".format(safe / 3600, (safe % 3600) / 60, safe % 60) else "%d:%02d".format(safe / 60, safe % 60)
}

package com.alimaher.myvideoplayer.player

import android.content.Context
import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.alimaher.myvideoplayer.R
import com.alimaher.myvideoplayer.Video
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun Page9PlayerScreen(video: Video, queue: List<Video>, onBack: () -> Unit, vm: PlayerViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var lockedUnlockVisible by remember { mutableStateOf(false) }
    var cleanCaptureInProgress by remember { mutableStateOf(false) }
    var clockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastPinchScreenshotMs by remember { mutableLongStateOf(0L) }
    val captureScope = rememberCoroutineScope()

    DisposableEffect(activity, lifecycleOwner, video.uri) {
        val window = activity?.window
        val oldStatus = window?.statusBarColor
        val oldNav = window?.navigationBarColor
        val oldBrightness = window?.attributes?.screenBrightness
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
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
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                vm.resumeFromLifecycle()
                playerView?.player = vm.mediaPlayer()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (activity != null) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, true)
                WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
                if (oldStatus != null) window.statusBarColor = oldStatus
                if (oldNav != null) window.navigationBarColor = oldNav
                if (oldBrightness != null) window.attributes = window.attributes.apply { screenBrightness = oldBrightness }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val state by vm.state.collectAsStateWithLifecycle()
    var gestureSpeed by remember { mutableStateOf(false) }
    var activeSideOsd by remember { mutableStateOf<String?>(null) }
    var osdTrigger by remember { mutableIntStateOf(0) }
    var rewindVisible by remember { mutableStateOf(false) }
    var rewindTrigger by remember { mutableIntStateOf(0) }
    var rewindChevronFrame by remember { mutableIntStateOf(0) }
    var forwardVisible by remember { mutableStateOf(false) }
    var forwardTrigger by remember { mutableIntStateOf(0) }
    var forwardChevronFrame by remember { mutableIntStateOf(0) }
    var playPulse by remember { mutableIntStateOf(0) }
    var showPlayPulse by remember { mutableStateOf(false) }
    var guideDismissed by remember(video.uri) { mutableStateOf(false) }
    var guideRequested by remember(video.uri) { mutableStateOf(false) }
    val screenshotPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            captureScope.launch {
                try {
                    captureCleanScreenshot(context, playerView?.videoSurfaceView as? TextureView)
                    android.widget.Toast.makeText(context, "تم حفظ لقطة الشاشة في Pictures/NovaPlayer", android.widget.Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    android.widget.Toast.makeText(context, "تعذر حفظ لقطة الشاشة: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
                } finally {
                    cleanCaptureInProgress = false
                }
            }
        } else {
            cleanCaptureInProgress = false
            android.widget.Toast.makeText(context, "يلزم إذن التخزين لحفظ لقطة الشاشة", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val onCleanScreenshot: () -> Unit = {
        cleanCaptureInProgress = true
        vm.dispatch(PlayerEvent.HideControls)
        activeSideOsd = null
        rewindVisible = false
        forwardVisible = false
        showPlayPulse = false
        gestureSpeed = false
        captureScope.launch {
            delay(120)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                screenshotPermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                try {
                    captureCleanScreenshot(context, playerView?.videoSurfaceView as? TextureView)
                    android.widget.Toast.makeText(context, "تم حفظ لقطة الشاشة في Pictures/NovaPlayer", android.widget.Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    android.widget.Toast.makeText(context, "تعذر حفظ لقطة الشاشة: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
                } finally {
                    cleanCaptureInProgress = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            clockTick = System.currentTimeMillis()
        }
    }

    LaunchedEffect(lockedUnlockVisible, (state as? PlayerUiState.Ready)?.locked) {
        if (lockedUnlockVisible && (state as? PlayerUiState.Ready)?.locked == true) {
            delay(2_500)
            lockedUnlockVisible = false
        }
    }

    LaunchedEffect(osdTrigger) {
        if (activeSideOsd != null) {
            delay(850)
            activeSideOsd = null
        }
    }

    LaunchedEffect(rewindTrigger) {
        if (rewindVisible) {
            rewindChevronFrame = 0
            repeat(3) {
                delay(80)
                rewindChevronFrame = it + 1
            }
            delay(500)
            rewindVisible = false
        }
    }

    LaunchedEffect(forwardTrigger) {
        if (forwardVisible) {
            forwardChevronFrame = 0
            repeat(3) {
                delay(80)
                forwardChevronFrame = it + 1
            }
            delay(500)
            forwardVisible = false
        }
    }

    LaunchedEffect(playPulse) {
        if (showPlayPulse) {
            delay(220)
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
                    1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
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
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply {
                            player = mediaPlayer
                            useController = false
                            playerView = this
                            resizeMode = when (current.aspectMode) {
                                "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        }
                    },
                    update = { view ->
                        view.player = mediaPlayer
                        playerView = view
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
                            var ignoreVerticalDrag = false
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    ignoreVerticalDrag = false
                                    if (offset.y < size.height * 0.10f || offset.y > size.height * 0.88f) {
                                        ignoreVerticalDrag = true
                                        return@detectVerticalDragGestures
                                    }
                                    verticalDelta = 0f
                                    isRightHalf = offset.x > size.width * 0.5f
                                    initialValue = if (isRightHalf) {
                                        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                        if (max > 0) audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max else current.volume
                                    } else {
                                        activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: current.brightness
                                    }
                                },
                                onVerticalDrag = { change, amount ->
                                    if (ignoreVerticalDrag) return@detectVerticalDragGestures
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
                        .pointerInput(current.settings.pinchScreenshotGesture, current.locked) {
                            if (!current.locked && current.settings.pinchScreenshotGesture) {
                                var pinchZoom = 1f
                                detectTransformGestures { centroid, _, zoom, _ ->
                                    if (zoom < 1f) pinchZoom *= zoom else if (zoom > 1f) pinchZoom = 1f
                                    val inSafeZone =
                                        centroid.x > size.width * 0.12f &&
                                            centroid.x < size.width * 0.88f &&
                                            centroid.y > size.height * 0.14f &&
                                            centroid.y < size.height * 0.86f
                                    val now = android.os.SystemClock.elapsedRealtime()
                                    if (pinchZoom < 0.82f && inSafeZone && now - lastPinchScreenshotMs >= 1_200L) {
                                        lastPinchScreenshotMs = now
                                        pinchZoom = 1f
                                        onCleanScreenshot()
                                    }
                                }
                            }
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
                                            rewindVisible = true
                                            rewindTrigger++
                                            vm.dispatch(PlayerEvent.SeekBy(-10_000L))
                                        } else {
                                            forwardVisible = true
                                            forwardTrigger++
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
                                    if (current.locked) lockedUnlockVisible = true
                                    else vm.dispatch(PlayerEvent.ToggleControls)
                                }
                            )
                        }
                )

                if (!current.locked && !cleanCaptureInProgress && activeSideOsd == "BRIGHTNESS") {
                    VolumeBrightnessPill(
                        icon = Icons.Default.BrightnessHigh,
                        progress = current.brightness,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp)
                    )
                }
                if (!current.locked && !cleanCaptureInProgress && activeSideOsd == "VOLUME") {
                    VolumeBrightnessPill(
                        icon = Icons.Default.VolumeUp,
                        progress = current.volume,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp)
                    )
                }

                if (!current.locked && !cleanCaptureInProgress && current.settings.showLiveClock) {
                    Text(
                        SimpleDateFormat("HH:mm", Locale.US).format(Date(clockTick)),
                        modifier = Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 8.dp)
                            .background(Color(0x66000000), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        color = Color.White,
                        fontSize = 10.sp
                    )
                }
                if (!current.locked && !cleanCaptureInProgress && current.settings.showRemainingTime) {
                    RemainingTimeBadge(
                        durationMs = current.durationMs,
                        vm = vm,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp)
                    )
                }

                AnimatedVisibility(
                    visible = !current.locked && !cleanCaptureInProgress && rewindVisible,
                    enter = fadeIn(tween(350)),
                    exit = fadeOut(tween(350)),
                    modifier = Modifier.align(Alignment.CenterStart)
                ) {
                    Box(
                        Modifier.size(width = 72.dp, height = 144.dp).clip(RoundedCornerShape(topEnd = 72.dp, bottomEnd = 72.dp))
                            .background(Color(0xCC2C2C2E))
                            .border(BorderStroke(1.dp, Color(0x66FFFFFF)), RoundedCornerShape(topEnd = 72.dp, bottomEnd = 72.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("«".repeat(rewindChevronFrame.coerceAtLeast(1)), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("10s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !current.locked && !cleanCaptureInProgress && forwardVisible,
                    enter = fadeIn(tween(350)),
                    exit = fadeOut(tween(350)),
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Box(
                        Modifier.size(width = 72.dp, height = 144.dp).clip(RoundedCornerShape(topStart = 72.dp, bottomStart = 72.dp))
                            .background(Color(0xCC2C2C2E))
                            .border(BorderStroke(1.dp, Color(0x66FFFFFF)), RoundedCornerShape(topStart = 72.dp, bottomStart = 72.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("»".repeat(forwardChevronFrame.coerceAtLeast(1)), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("10s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !current.locked && !cleanCaptureInProgress && showPlayPulse,
                    enter = fadeIn(tween(50)),
                    exit = fadeOut(tween(220)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Icon(
                        if (current.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(48.dp)
                    )
                }

                if (!current.locked && !cleanCaptureInProgress) {
                    AnimatedVisibility(
                        visible = current.controlsVisible,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        XPlayerControls(current, queue, vm, onBack, onCleanScreenshot) {
                            guideRequested = true
                            guideDismissed = false
                        }
                    }
                }

                if (guideRequested || (!current.settings.hasSeenPlayerGuide && !guideDismissed)) {
                    ProGestureCoachmarkOverlay(
                        onDismiss = {
                            guideRequested = false
                            guideDismissed = true
                            vm.dispatch(PlayerEvent.ToggleSetting("hasSeenPlayerGuide", true))
                        }
                    )
                }

                if (current.locked && lockedUnlockVisible) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 18.dp)
                            .size(40.dp).clip(CircleShape).background(Color(0xCC000000))
                            .noRippleClickable { lockedUnlockVisible = false; vm.dispatch(PlayerEvent.Unlock) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Lock, "فتح القفل", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    }
                }

                if (!current.locked && !cleanCaptureInProgress && gestureSpeed) {
                    Text(
                        text = "سرعة ${current.settings.longPressSpeedValue}× >>",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp).height(26.dp).background(Color.Black.copy(0.75f), RoundedCornerShape(20.dp)).padding(horizontal = 10.dp),
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun ProGestureCoachmarkOverlay(onDismiss: () -> Unit) {
    val scrollState = rememberScrollState()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xD90A0B0E))
            .verticalScroll(scrollState)
            .noRippleClickable(onDismiss)
            .padding(horizontal = 10.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 420.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CoachmarkSide(
                    modifier = Modifier.weight(0.22f),
                    icon = Icons.Default.WbSunny,
                    title = "السطوع",
                    detail = "سحب رأسي",
                    arrowsUp = true
                )
                Column(
                    Modifier.weight(0.56f).padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Canvas(Modifier.size(42.dp, 28.dp)) {
                        drawLine(Color.White, Offset(size.width / 2f, size.height), Offset(size.width / 2f, 5f), 3f)
                        drawLine(Color.White, Offset(size.width / 2f, 5f), Offset(size.width / 2f - 7f, 13f), 3f)
                        drawLine(Color.White, Offset(size.width / 2f, 5f), Offset(size.width / 2f + 7f, 13f), 3f)
                    }
                    Text(
                        "أدوات التشغيل: السرعة، المؤقت، والتدوير",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x33FFFFFF))
                            .border(BorderStroke(1.dp, Color(0x55FFFFFF)), RoundedCornerShape(18.dp))
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        CoachmarkBadge("نقر مزدوج بالمنتصف: تشغيل / إيقاف")
                        CoachmarkBadge("ضغط مطول: تسريع مؤقت")
                        Canvas(Modifier.size(86.dp, 30.dp)) {
                            val center = size.width / 2f
                            val y = size.height / 2f
                            drawLine(Color.White, Offset(5f, y), Offset(center - 8f, y), 3f)
                            drawLine(Color.White, Offset(size.width - 5f, y), Offset(center + 8f, y), 3f)
                            drawLine(Color.White, Offset(center - 8f, y), Offset(center - 18f, y - 8f), 3f)
                            drawLine(Color.White, Offset(center - 8f, y), Offset(center - 18f, y + 8f), 3f)
                            drawLine(Color.White, Offset(center + 8f, y), Offset(center + 18f, y - 8f), 3f)
                            drawLine(Color.White, Offset(center + 8f, y), Offset(center + 18f, y + 8f), 3f)
                        }
                        Text(
                            "ضمّ إصبعين للداخل: لقطة شاشة فورية",
                            color = Color.White,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(22.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                    ) {
                        Text("فهمت، ابدأ المشاهدة", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                CoachmarkSide(
                    modifier = Modifier.weight(0.22f),
                    icon = Icons.Default.VolumeUp,
                    title = "الصوت",
                    detail = "سحب رأسي",
                    arrowsUp = false
                )
            }
            Text(
                "« 10s     10s »\nنقر مزدوج للتقديم والترجيع",
                modifier = Modifier.align(Alignment.Center).offset(y = 126.dp),
                color = Color.White,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun CoachmarkSide(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    detail: String,
    arrowsUp: Boolean
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Canvas(Modifier.fillMaxWidth().height(105.dp)) {
            val x = size.width / 2f
            val top = if (arrowsUp) size.height * .18f else size.height * .82f
            val bottom = if (arrowsUp) size.height * .82f else size.height * .18f
            drawLine(Color.White, Offset(x, top), Offset(x, bottom), 3f)
            drawLine(Color.White, Offset(x, top), Offset(x - 8f, top + if (arrowsUp) 10f else -10f), 3f)
            drawLine(Color.White, Offset(x, top), Offset(x + 8f, top + if (arrowsUp) 10f else -10f), 3f)
            drawLine(Color.White, Offset(x, bottom), Offset(x - 8f, bottom + if (arrowsUp) -10f else 10f), 3f)
            drawLine(Color.White, Offset(x, bottom), Offset(x + 8f, bottom + if (arrowsUp) -10f else 10f), 3f)
        }
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(27.dp))
        Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(detail, color = Color.White.copy(alpha = .8f), fontSize = 10.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CoachmarkBadge(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0x22FFFFFF)).padding(horizontal = 7.dp, vertical = 7.dp),
        color = Color.White,
        fontSize = 11.sp,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun VolumeBrightnessPill(icon: ImageVector, progress: Float, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(46.dp).height(168.dp).clip(CircleShape)
            .background(Color(0xCC1C1C1E))
            .border(BorderStroke(1.dp, Color(0x44FFFFFF)), CircleShape)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Box(
            Modifier.width(5.dp).height(96.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.28f))
        ) {
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(progress.coerceIn(0f, 1f))
                    .align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.primary)
            )
        }
        Text(
            String.format(Locale.US, "%.0f%%", progress.coerceIn(0f, 1f) * 100f),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XPlayerControls(
    s: PlayerUiState.Ready,
    queue: List<Video>,
    vm: PlayerViewModel,
    onBack: () -> Unit,
    onCleanScreenshot: () -> Unit,
    onShowGuide: () -> Unit
) {
    var showSpeedDrawer by remember { mutableStateOf(false) }
    var showSleepDrawer by remember { mutableStateOf(false) }
    var sleepMinutes by remember(s.uri, s.sleepTimerRemainingMs) {
        mutableFloatStateOf(((s.sleepTimerRemainingMs ?: 0L) / 60_000f).coerceIn(0f, 120f))
    }
    var showPlaylist by remember { mutableStateOf(false) }
    var reordering by remember { mutableStateOf(false) }
    var playlist by remember(queue) { mutableStateOf(queue) }
    var backgroundActive by remember { mutableStateOf(false) }
    val defaultToolbarOrder = listOf("speed", "sleep", "background", "mute", "orientation", "screenshot")
    val configuredToolbarOrder = s.settings.toolbarOrder.split(',')
        .map { it.trim() }
        .filter { it in defaultToolbarOrder }
        .distinct()
    val toolbarOrder = configuredToolbarOrder + defaultToolbarOrder.filterNot(configuredToolbarOrder::contains)

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(110.dp)
                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(130.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x73000000))))
        )

        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .padding(top = 28.dp, start = 12.dp, end = 12.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIcon(Icons.Default.MoreVert, 28, "المزيد", Modifier.size(42.dp).noRippleClickable { vm.dispatch(PlayerEvent.SetSheet(PlayerSheet.MENU)) })
            Spacer(Modifier.width(10.dp))
            PlayerIcon(Icons.Default.PlaylistPlay, 28, "قائمة التشغيل", Modifier.size(42.dp).noRippleClickable { showPlaylist = true })
            PlayerIcon(Icons.Default.HelpOutline, 24, "شرح الإيماءات", Modifier.size(42.dp).noRippleClickable(onShowGuide))
            Text(
                s.title,
                Modifier.weight(1f).padding(horizontal = 12.dp),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End
            )
            Box(
                Modifier.size(40.dp).noRippleClickable { vm.dispatch(PlayerEvent.Back); onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.ArrowForward, "رجوع", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }

        Row(
            Modifier.align(if (s.settings.toolbarAlignRight) Alignment.TopEnd else Alignment.TopStart)
                .padding(top = 80.dp, start = 14.dp, end = 14.dp).height(42.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            toolbarOrder.forEach { tool ->
                when (tool) {
                    "speed" -> ToolCircle(onClick = { showSpeedDrawer = true }, active = s.speed != 1.0f) {
                        Icon(Icons.Default.Speed, "السرعة", tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    "sleep" -> SleepTimerButton(s, vm, onClick = { showSleepDrawer = true })
                    "background" -> ToolCircle(onClick = { backgroundActive = true; vm.dispatch(PlayerEvent.ToggleBackground) }, active = backgroundActive) {
                        Icon(Icons.Default.Headphones, null, tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    "mute" -> ToolCircle(onClick = { vm.dispatch(PlayerEvent.ToggleMute) }, active = s.muted) {
                        Icon(if (s.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    "orientation" -> ToolCircle(onClick = { vm.dispatch(PlayerEvent.ToggleOrientation) }, active = s.orientationMode != 0) {
                        val orientationIcon = when (s.orientationMode) {
                            1 -> Icons.Default.ScreenLockLandscape
                            2 -> Icons.Default.ScreenLockPortrait
                            else -> Icons.Default.ScreenRotation
                        }
                        Icon(orientationIcon, null, tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    "screenshot" -> ToolCircle(onClick = onCleanScreenshot) {
                        Icon(Icons.Default.PhotoCamera, null, tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    else -> Unit
                }
            }
        }

        BottomSeekbar(s, vm, Modifier.align(Alignment.BottomCenter).fillMaxWidth().displayCutoutPadding().padding(horizontal = 20.dp).padding(bottom = 84.dp))

        BoxWithConstraints(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().height(62.dp).padding(bottom = 24.dp)
        ) {
            PlayerIcon(Icons.Default.AspectRatio, 22, "نسبة العرض", Modifier.align(Alignment.CenterStart).padding(start = 14.dp).noRippleClickable {
                    val next = when (s.aspectMode) { "fit" -> "fill"; "fill" -> "zoom"; else -> "fit" }
                    vm.dispatch(PlayerEvent.SetAspect(next))
                })
            PlayerIcon(Icons.Default.Replay10, 31, "رجوع 10 ثوانٍ", Modifier.align(Alignment.CenterStart).offset(x = maxWidth * 0.25f - 15.5.dp).noRippleClickable { vm.dispatch(PlayerEvent.SeekBy(-10_000L)) })
            PlayerIcon(Icons.Default.Forward10, 31, "تقديم 10 ثوانٍ", Modifier.align(Alignment.CenterStart).offset(x = maxWidth * 0.75f - 15.5.dp).noRippleClickable { vm.dispatch(PlayerEvent.SeekBy(10_000L)) })
            PlayerIcon(Icons.Default.SkipPrevious, 31, "السابق", Modifier.align(Alignment.Center).offset(x = (-68).dp).noRippleClickable { vm.dispatch(PlayerEvent.Previous) })
            Box(
                Modifier.align(Alignment.Center).size(62.dp).border(BorderStroke(1.5.dp, Color.White), CircleShape)
                    .background(Color.Transparent, CircleShape)
                    .noRippleClickable { vm.dispatch(PlayerEvent.TogglePlay) },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (s.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "تشغيل أو إيقاف", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            PlayerIcon(Icons.Default.SkipNext, 31, "التالي", Modifier.align(Alignment.Center).offset(x = 68.dp).noRippleClickable { vm.dispatch(PlayerEvent.Next) })
        }

        Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 14.dp, bottom = 24.dp).size(40.dp)
                .noRippleClickable { vm.dispatch(PlayerEvent.Lock) },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.LockOpen, "قفل", tint = Color.White, modifier = Modifier.size(22.dp))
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
                                    .background(if (s.speed == speed) MaterialTheme.colorScheme.primary else Color(0x2EFFFFFF))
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

        AnimatedVisibility(
            visible = showSleepDrawer,
            enter = slideInHorizontally { -it } + fadeIn(tween(180)),
            exit = slideOutHorizontally { -it } + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Column(
                Modifier.fillMaxHeight().width(300.dp).background(Color(0xD9000000))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth().clickable { showSleepDrawer = false }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("مؤقت النوم", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(18.dp))
                Text("${sleepMinutes.roundToInt()} دقيقة", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = sleepMinutes,
                    onValueChange = {
                        sleepMinutes = it
                        vm.dispatch(PlayerEvent.SetSleepTimer(it.roundToInt() * 60_000L))
                    },
                    valueRange = 0f..120f,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0", color = Color.White, fontSize = 11.sp)
                    Text("120", color = Color.White, fontSize = 11.sp)
                }
                Spacer(Modifier.height(18.dp))
                listOf(
                    listOf(0L to "إيقاف", 10L to "10m", 15L to "15m", 30L to "30m"),
                    listOf(45L to "45m", 60L to "60m", 90L to "90m", -1L to "نهاية الفيديو")
                ).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (minutes, label) ->
                            Box(
                                Modifier.weight(1f).size(54.dp).clip(CircleShape)
                                    .background(if (minutes >= 0L && sleepMinutes.roundToInt() == minutes.toInt()) MaterialTheme.colorScheme.primary else Color(0x2EFFFFFF))
                                    .clickable {
                                        val value = if (minutes < 0L) (s.durationMs - s.positionMs).coerceAtLeast(0L) else minutes * 60_000L
                                        sleepMinutes = (value / 60_000f).coerceIn(0f, 120f)
                                        vm.dispatch(PlayerEvent.SetSleepTimer(value))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, color = Color.White, fontSize = if (minutes < 0L) 9.sp else 11.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        PlaylistDrawer(
            visible = showPlaylist,
            playlist = playlist,
            reordering = reordering,
            onReorderingChange = { reordering = it },
            onDismiss = { showPlaylist = false },
            onPlaylistChanged = { next ->
                playlist = next
                vm.dispatch(PlayerEvent.SetQueue(next, s.uri.toString()))
            },
            current = s,
            vm = vm
        )
    }

    PlayerSheets(s, queue, vm)
}

@Composable
private fun PlaylistDrawer(
    visible: Boolean,
    playlist: List<Video>,
    reordering: Boolean,
    onReorderingChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onPlaylistChanged: (List<Video>) -> Unit,
    current: PlayerUiState.Ready,
    vm: PlayerViewModel
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally { -it } + fadeIn(tween(180)),
        exit = slideOutHorizontally { -it } + fadeOut(tween(150)),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onDismiss)) {
            Column(
                Modifier.width(310.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp))
                    .background(Color(0xCC121214))
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("قائمة التشغيل", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${playlist.size} فيديو", color = Color.LightGray, fontSize = 12.sp)
                    IconButton(onClick = { vm.dispatch(PlayerEvent.ToggleRepeat) }) {
                        Icon(Icons.Default.Repeat, "تكرار", tint = if (current.settings.repeatEnabled) MaterialTheme.colorScheme.primary else Color.White)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, "إغلاق", tint = Color.White)
                    }
                }
                LazyColumn {
                    items(playlist, key = { it.id }, contentType = { "video" }) { item ->
                        val active = item.uri == current.uri
                        Row(
                            Modifier.fillMaxWidth().height(68.dp)
                                .background(if (active) Color(0x33FFFFFF) else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { vm.dispatch(PlayerEvent.Open(item.uri, item.name)); onDismiss() }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                onPlaylistChanged(playlist.filterNot { it.id == item.id })
                            }) {
                                Icon(Icons.Default.Close, "إزالة", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                item.name,
                                Modifier.weight(1f).padding(horizontal = 6.dp),
                                color = if (active) Color.White else Color.LightGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp
                            )
                            if (reordering) {
                                IconButton(onClick = {
                                    val index = playlist.indexOfFirst { it.id == item.id }
                                    if (index > 0) {
                                        onPlaylistChanged(playlist.toMutableList().apply { add(index - 1, removeAt(index)) })
                                    }
                                }) { Icon(Icons.Default.ArrowUpward, "تحريك لأعلى", tint = Color.White, modifier = Modifier.size(18.dp)) }
                                IconButton(onClick = {
                                    val index = playlist.indexOfFirst { it.id == item.id }
                                    if (index >= 0 && index < playlist.lastIndex) {
                                        onPlaylistChanged(playlist.toMutableList().apply { add(index + 1, removeAt(index)) })
                                    }
                                }) { Icon(Icons.Default.ArrowDownward, "تحريك لأسفل", tint = Color.White, modifier = Modifier.size(18.dp)) }
                            }
                            IconButton(onClick = { onReorderingChange(!reordering) }) {
                                Icon(Icons.Default.DragHandle, "إعادة ترتيب", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCircle(onClick: () -> Unit, active: Boolean = false, size: Int = 42, content: @Composable () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(if (active) primary else Color(0xB31E1E24))
            .border(BorderStroke(1.dp, if (active) primary else Color(0x66FFFFFF)), CircleShape)
            .noRippleClickable(onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun SleepTimerButton(s: PlayerUiState.Ready, vm: PlayerViewModel, onClick: () -> Unit) {
    LaunchedEffect(s.sleepTimerEndElapsedMs) {
        val endElapsedMs = s.sleepTimerEndElapsedMs
        if (endElapsedMs != null) {
            while (true) {
                val remainingMs = (endElapsedMs - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                if (remainingMs == 0L) break
                delay(500L)
            }
            vm.dispatch(PlayerEvent.SleepTimerFinished)
        }
    }
    ToolCircle(onClick = onClick, active = s.sleepTimerRemainingMs != null) {
        Icon(
            Icons.Default.Timer,
            if (s.sleepTimerRemainingMs == null) "مؤقت النوم" else formatMinuteSecond(s.sleepTimerRemainingMs),
            tint = Color.White,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun PlayerIcon(icon: ImageVector, size: Int, description: String?, modifier: Modifier = Modifier) {
    Box(modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun RemainingTimeBadge(durationMs: Long, vm: PlayerViewModel, modifier: Modifier = Modifier) {
    val position by vm.playbackPosition.collectAsStateWithLifecycle()
    Text(
        "-${formatMinuteSecond((durationMs - position).coerceAtLeast(0L))}",
        modifier = modifier.background(Color(0x66000000), RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
        color = Color.White,
        fontSize = 10.sp
    )
}

@Composable
private fun BottomSeekbar(s: PlayerUiState.Ready, vm: PlayerViewModel, modifier: Modifier = Modifier) {
    val position by vm.playbackPosition.collectAsStateWithLifecycle()
    val progress = if (s.durationMs > 0L) (position.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
    var dragging by remember(s.uri) { mutableStateOf(false) }
    var seekValue by remember(s.uri) { mutableFloatStateOf(progress) }
    val visibleProgress = if (dragging) seekValue else progress
    val accent = MaterialTheme.colorScheme.primary

    Row(modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(position), Modifier.width(46.dp), color = Color.White, fontSize = 13.sp, maxLines = 1)
        Box(Modifier.weight(1f).height(44.dp)) {
            Canvas(
                Modifier.fillMaxWidth().height(32.dp).align(Alignment.Center)
                    .pointerInput(s.durationMs) {
                        detectTapGestures { offset ->
                            if (s.durationMs > 0L && size.width > 0) {
                                val value = (offset.x / size.width).coerceIn(0f, 1f)
                                seekValue = value
                                vm.dispatch(PlayerEvent.SeekTo((value * s.durationMs).toLong()))
                            }
                        }
                    }
                    .pointerInput(s.durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                seekValue = if (size.width > 0) (offset.x / size.width).coerceIn(0f, 1f) else progress
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                if (size.width > 0) {
                                    seekValue = (seekValue + amount / size.width).coerceIn(0f, 1f)
                                    if (s.durationMs > 0L) vm.dispatch(PlayerEvent.SeekTo((seekValue * s.durationMs).toLong()))
                                }
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false }
                        )
                    }
            ) {
                val centerY = size.height / 2f
                val trackHeight = 3.dp.toPx()
                drawRoundRect(
                    color = Color(0x80FFFFFF),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width, trackHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f)
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width * visibleProgress, trackHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f)
                )
                drawCircle(Color.White, radius = 6.5.dp.toPx(), center = Offset(size.width * visibleProgress, centerY))
            }
            if (dragging) {
                Text(
                    formatTime((visibleProgress * s.durationMs).toLong()),
                    Modifier.align(Alignment.TopCenter)
                        .background(Color(0xCC000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White,
                    fontSize = 13.sp
                )
            }
        }
        Text(
            "-${formatMinuteSecond((s.durationMs - position).coerceAtLeast(0L))}",
            Modifier.width(52.dp),
            color = Color.White,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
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
                PlayerSheet.QUEUE -> {
                    Text("قائمة التشغيل", color = Color.White, fontWeight = FontWeight.Bold)
                    queue.forEach { video ->
                        TextButton({ vm.dispatch(PlayerEvent.Open(video.uri, video.name)); vm.dispatch(PlayerEvent.SetSheet(null)) }, Modifier.fillMaxWidth()) {
                            Text(video.name, color = if (video.uri == s.uri) MaterialTheme.colorScheme.primary else Color.White, maxLines = 1, modifier = Modifier.fillMaxWidth())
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

@Composable
private fun Modifier.noRippleClickable(onClick: () -> Unit): Modifier =
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )

@Suppress("DEPRECATION")
private fun captureCleanScreenshot(context: Context, textureView: TextureView?): Uri {
    val bitmap = textureView?.getBitmap() ?: error("Video frame is not available")
    var outputUri: Uri? = null
    try {
        require(bitmap.width > 0 && bitmap.height > 0) { "Video frame is empty" }
        val resolver = context.contentResolver
        val fileName = "NovaPlayer_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NovaPlayer")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "NovaPlayer")
                check(directory.exists() || directory.mkdirs()) { "Unable to create Pictures/NovaPlayer" }
                put(MediaStore.Images.Media.DATA, File(directory, fileName).absolutePath)
            }
        }
        val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Unable to create screenshot file")
        outputUri = insertedUri
        resolver.openOutputStream(insertedUri, "w")?.use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Unable to encode screenshot" }
        } ?: error("Unable to open screenshot file")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            check(resolver.update(insertedUri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) > 0) {
                "Unable to finalize screenshot"
            }
        }
        return insertedUri
    } catch (error: Exception) {
        outputUri?.let { context.contentResolver.delete(it, null, null) }
        throw error
    } finally {
        bitmap.recycle()
    }
}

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
                CircleTool("مؤقت", Icons.Default.Timer, s.sleepTimerRemainingMs != null) { vm.dispatch(PlayerEvent.SetSleepTimer(0L)) }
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
    return if (safe >= 3600) String.format(Locale.US, "%d:%02d:%02d", safe / 3600, (safe % 3600) / 60, safe % 60) else String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
}

private fun formatMinuteSecond(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    return String.format(Locale.US, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L)
}

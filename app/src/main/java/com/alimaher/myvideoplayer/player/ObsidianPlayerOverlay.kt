package com.alimaher.myvideoplayer.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val ObsidianEmerald = Color(0xFF2CE6B8)
private val ObsidianEmeraldGlow = Color(0x382CE6B8)
private val ObsidianHairline = Color.White.copy(alpha = 0.14f)
private val ObsidianCapsuleShape = RoundedCornerShape(24.dp)
private val ObsidianDockShape = RoundedCornerShape(26.dp)
private val ObsidianTabular = TextStyle(fontFeatureSettings = "tnum")
private val ObsidianCapsuleBrush = Brush.verticalGradient(listOf(Color(0xD10B1016), Color(0xC2121A24)))
private val ObsidianDockBrush = Brush.verticalGradient(listOf(Color(0xE60B1016), Color(0xD2121A24)))
private const val ObsidianToolbarDefault = "speed,sleep,background,mute,orientation,screenshot"
private const val ObsidianAutoHideMs = 3_500L
private const val ObsidianSeekCueHoldMs = 1_000L
private const val ObsidianSeekCueStepMs = 10_000L
private val ObsidianSpeedSteps = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private val ObsidianSleepSteps = listOf(15L, 30L, 60L, 0L)

@UnstableApi
@Composable
fun ObsidianPlayerOverlay(
    s: PlayerUiState.Ready,
    vm: PlayerViewModel,
    onBack: () -> Unit,
    onCleanScreenshot: () -> Unit,
    onInteraction: () -> Unit,
    activeSideOsd: String?,
    seekCueForward: Boolean,
    seekCueTrigger: Int,
    captureInProgress: Boolean,
    modifier: Modifier = Modifier
) {
    var lastTouchAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var resolution by remember(s.uri) { mutableStateOf<String?>(null) }
    var backgroundActive by remember { mutableStateOf(false) }
    var sleepCycle by remember { mutableIntStateOf(0) }
    var rewindVisible by remember { mutableStateOf(false) }
    var forwardVisible by remember { mutableStateOf(false) }
    var rewindTotalMs by remember { mutableLongStateOf(0L) }
    var forwardTotalMs by remember { mutableLongStateOf(0L) }
    var rewindCue by remember { mutableIntStateOf(0) }
    var forwardCue by remember { mutableIntStateOf(0) }
    var rewindSeenAt by remember { mutableLongStateOf(0L) }
    var forwardSeenAt by remember { mutableLongStateOf(0L) }

    val notifyInteraction: () -> Unit = {
        lastTouchAt = SystemClock.elapsedRealtime()
        onInteraction()
    }

    val toolbarOrder = remember(s.settings.toolbarOrder) {
        val defaults = ObsidianToolbarDefault.split(',')
        val configured = s.settings.toolbarOrder.split(',').map { it.trim() }
            .filter { it in defaults }.distinct()
        configured + defaults.filterNot(configured::contains)
    }

    LaunchedEffect(s.uri) {
        while (true) {
            resolution = obsidianResolutionBadge(vm.mediaPlayer())
            delay(1_500L)
        }
    }

    LaunchedEffect(s.controlsVisible, s.playing, s.locked, s.sheet, captureInProgress, lastTouchAt) {
        if (s.controlsVisible && s.playing && !s.locked && s.sheet == null && !captureInProgress) {
            delay(ObsidianAutoHideMs)
            vm.dispatch(PlayerEvent.HideControls)
        }
    }

    LaunchedEffect(seekCueTrigger) {
        if (seekCueTrigger <= 0) return@LaunchedEffect
        val now = SystemClock.elapsedRealtime()
        if (seekCueForward) {
            forwardTotalMs = if (now - forwardSeenAt <= ObsidianSeekCueHoldMs) forwardTotalMs + ObsidianSeekCueStepMs else ObsidianSeekCueStepMs
            forwardSeenAt = now
            forwardVisible = true
            forwardCue++
            rewindVisible = false
        } else {
            rewindTotalMs = if (now - rewindSeenAt <= ObsidianSeekCueHoldMs) rewindTotalMs + ObsidianSeekCueStepMs else ObsidianSeekCueStepMs
            rewindSeenAt = now
            rewindVisible = true
            rewindCue++
            forwardVisible = false
        }
    }

    LaunchedEffect(forwardCue) {
        if (forwardCue > 0) {
            delay(ObsidianSeekCueHoldMs)
            forwardVisible = false
            forwardTotalMs = 0L
        }
    }

    LaunchedEffect(rewindCue) {
        if (rewindCue > 0) {
            delay(ObsidianSeekCueHoldMs)
            rewindVisible = false
            rewindTotalMs = 0L
        }
    }

    val handleTool: (String) -> Unit = { tool ->
        notifyInteraction()
        when (tool) {
            "speed" -> vm.dispatch(PlayerEvent.SetSpeed(obsidianNextSpeed(s.speed)))
            "sleep" -> {
                val minutes = ObsidianSleepSteps[sleepCycle % ObsidianSleepSteps.size]
                sleepCycle = (sleepCycle + 1) % ObsidianSleepSteps.size
                vm.dispatch(PlayerEvent.SetSleepTimer(minutes * 60_000L))
                vm.feedbackForUi(if (minutes == 0L) "تم إيقاف مؤقت النوم" else "مؤقت النوم: $minutes دقيقة")
            }
            "background" -> {
                backgroundActive = true
                vm.dispatch(PlayerEvent.ToggleBackground)
            }
            "mute" -> vm.dispatch(PlayerEvent.ToggleMute)
            "orientation" -> vm.dispatch(PlayerEvent.ToggleOrientation)
            "screenshot" -> onCleanScreenshot()
        }
    }

    val chromeVisible = s.controlsVisible && !s.locked && !captureInProgress

    Box(modifier.fillMaxSize()) {
        if (activeSideOsd == "VOLUME" && !s.locked && !captureInProgress) {
            ObsidianVerticalPill(
                icon = Icons.Default.VolumeUp,
                progress = s.volume,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 28.dp)
            )
        }
        if (activeSideOsd == "BRIGHTNESS" && !s.locked && !captureInProgress) {
            ObsidianVerticalPill(
                icon = Icons.Default.BrightnessHigh,
                progress = s.brightness,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 28.dp)
            )
        }

        AnimatedVisibility(
            visible = rewindVisible && !s.locked && !captureInProgress,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.Center).offset(x = (-86).dp, y = (-42).dp)
        ) {
            ObsidianSeekCapsule(
                text = "<< ${rewindTotalMs.coerceAtLeast(ObsidianSeekCueStepMs) / 1000}s",
                forward = false
            )
        }

        AnimatedVisibility(
            visible = forwardVisible && !s.locked && !captureInProgress,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.Center).offset(x = 86.dp, y = (-42).dp)
        ) {
            ObsidianSeekCapsule(
                text = "${forwardTotalMs.coerceAtLeast(ObsidianSeekCueStepMs) / 1000}s >>",
                forward = true
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            ObsidianTopCapsule(
                s = s,
                resolution = resolution,
                toolbarOrder = toolbarOrder,
                backgroundActive = backgroundActive,
                sleepActive = s.sleepTimerEndElapsedMs != null,
                onBack = { notifyInteraction(); onBack() },
                onTool = handleTool,
                onLock = { notifyInteraction(); vm.dispatch(PlayerEvent.Lock) },
                onInteraction = notifyInteraction
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ObsidianControlDock(s = s, vm = vm, onInteraction = notifyInteraction)
        }
    }
}

@UnstableApi
private fun obsidianResolutionBadge(player: Player?): String? {
    val format = (player as? ExoPlayer)?.videoFormat ?: return null
    val width = format.width
    val height = format.height
    if (width <= 0 || height <= 0) return null
    return when {
        width >= 3_400 || height >= 2_000 -> "4K"
        width >= 1_900 || height >= 1_000 -> "FHD"
        width >= 1_200 || height >= 700 -> "HD"
        else -> null
    }
}

@Composable
private fun ObsidianTopCapsule(
    s: PlayerUiState.Ready,
    resolution: String?,
    toolbarOrder: List<String>,
    backgroundActive: Boolean,
    sleepActive: Boolean,
    onBack: () -> Unit,
    onTool: (String) -> Unit,
    onLock: () -> Unit,
    onInteraction: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(ObsidianCapsuleShape)
            .background(ObsidianCapsuleBrush)
            .border(BorderStroke(1.dp, ObsidianHairline), ObsidianCapsuleShape)
            .padding(horizontal = 9.dp, vertical = 7.dp)
            .obsidianTrackInteraction(onInteraction),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), CircleShape)
                .obsidianNoRippleClickable(onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White, modifier = Modifier.size(20.dp))
        }

        Spacer(Modifier.width(10.dp))

        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s.title,
                modifier = Modifier.weight(1f, fill = false),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (resolution != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = resolution,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .background(ObsidianEmeraldGlow)
                        .border(BorderStroke(1.dp, ObsidianEmerald.copy(alpha = 0.55f)), RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    color = ObsidianEmerald,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    style = ObsidianTabular,
                    maxLines = 1
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Row(
            Modifier.weight(1.5f, fill = false).height(36.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            toolbarOrder.forEach { tool ->
                when (tool) {
                    "speed" -> ObsidianGlassToolButton(
                        icon = Icons.Default.Speed,
                        description = "السرعة",
                        active = abs(s.speed - 1f) > 0.01f,
                        onClick = { onTool("speed") }
                    )
                    "sleep" -> ObsidianGlassToolButton(
                        icon = Icons.Default.Timer,
                        description = "مؤقت النوم",
                        active = sleepActive,
                        onClick = { onTool("sleep") }
                    )
                    "background" -> ObsidianGlassToolButton(
                        icon = Icons.Default.Headphones,
                        description = "التشغيل في الخلفية",
                        active = backgroundActive,
                        onClick = { onTool("background") }
                    )
                    "mute" -> ObsidianGlassToolButton(
                        icon = if (s.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        description = "كتم الصوت",
                        active = s.muted,
                        onClick = { onTool("mute") }
                    )
                    "orientation" -> ObsidianGlassToolButton(
                        icon = when (s.orientationMode) {
                            1 -> Icons.Default.ScreenLockLandscape
                            2 -> Icons.Default.ScreenLockPortrait
                            else -> Icons.Default.ScreenRotation
                        },
                        description = "قفل الاتجاه",
                        active = s.orientationMode != 0,
                        onClick = { onTool("orientation") }
                    )
                    "screenshot" -> ObsidianGlassToolButton(
                        icon = Icons.Default.PhotoCamera,
                        description = "لقطة شاشة",
                        onClick = { onTool("screenshot") }
                    )
                }
            }
            ObsidianGlassToolButton(
                icon = Icons.Default.LockOpen,
                description = "قفل الشاشة",
                active = s.locked,
                onClick = onLock
            )
        }
    }
}

@Composable
private fun ObsidianGlassToolButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(36.dp).clip(CircleShape)
            .background(if (active) ObsidianEmeraldGlow else Color.White.copy(alpha = 0.07f))
            .border(BorderStroke(1.dp, if (active) ObsidianEmerald else Color.White.copy(alpha = 0.12f)), CircleShape)
            .obsidianNoRippleClickable(onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (active) ObsidianEmerald else Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun ObsidianVerticalPill(icon: ImageVector, progress: Float, modifier: Modifier = Modifier) {
    val level = progress.coerceIn(0f, 1f)
    Column(
        modifier.width(44.dp).height(170.dp).clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xF20B1016), Color(0xE8121A24))))
            .border(BorderStroke(1.dp, ObsidianHairline), CircleShape)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Icon(icon, null, tint = ObsidianEmerald, modifier = Modifier.size(18.dp))
        Box(
            Modifier.width(5.dp).height(96.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
        ) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(level)
                    .background(Brush.verticalGradient(listOf(ObsidianEmerald, ObsidianEmerald.copy(alpha = 0.62f))))
            )
        }
        Text(
            text = "${(level * 100f).roundToInt()}%",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            style = ObsidianTabular,
            maxLines = 1
        )
    }
}

@Composable
private fun ObsidianSeekCapsule(text: String, forward: Boolean) {
    Row(
        Modifier.clip(CircleShape)
            .background(
                Brush.horizontalGradient(
                    if (forward) listOf(Color(0xE6121A24), Color(0xD10B1016))
                    else listOf(Color(0xD10B1016), Color(0xE6121A24))
                )
            )
            .border(BorderStroke(1.dp, ObsidianEmerald.copy(alpha = 0.32f)), CircleShape)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (!forward) {
            Icon(Icons.Default.FastRewind, null, tint = ObsidianEmerald, modifier = Modifier.size(16.dp))
        }
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            style = ObsidianTabular,
            maxLines = 1
        )
        if (forward) {
            Icon(Icons.Default.FastForward, null, tint = ObsidianEmerald, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ObsidianControlDock(s: PlayerUiState.Ready, vm: PlayerViewModel, onInteraction: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(ObsidianDockShape)
            .background(ObsidianDockBrush)
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), ObsidianDockShape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .obsidianTrackInteraction(onInteraction)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column {
                ObsidianSeekRow(s = s, vm = vm, onInteraction = onInteraction)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().height(64.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ObsidianSpeedPill(speed = s.speed) {
                        onInteraction()
                        vm.dispatch(PlayerEvent.SetSpeed(obsidianNextSpeed(s.speed)))
                    }
                    Spacer(Modifier.weight(1f))
                    ObsidianDockIcon(Icons.Default.Replay10, "رجوع 10 ثوانٍ") {
                        onInteraction()
                        vm.dispatch(PlayerEvent.SeekBy(-ObsidianSeekCueStepMs))
                    }
                    Spacer(Modifier.width(14.dp))
                    ObsidianPlayButton(playing = s.playing) {
                        onInteraction()
                        vm.dispatch(PlayerEvent.TogglePlay)
                    }
                    Spacer(Modifier.width(14.dp))
                    ObsidianDockIcon(Icons.Default.Forward10, "تقديم 10 ثوانٍ") {
                        onInteraction()
                        vm.dispatch(PlayerEvent.SeekBy(ObsidianSeekCueStepMs))
                    }
                    Spacer(Modifier.weight(1f))
                    ObsidianDockIcon(Icons.Default.AspectRatio, "نسبة العرض: ${s.aspectMode}") {
                        onInteraction()
                        val next = when (s.aspectMode) {
                            "fit" -> "fill"
                            "fill" -> "zoom"
                            else -> "fit"
                        }
                        vm.dispatch(PlayerEvent.SetAspect(next))
                    }
                }
            }
        }
    }
}

@Composable
private fun ObsidianSeekRow(s: PlayerUiState.Ready, vm: PlayerViewModel, onInteraction: () -> Unit) {
    val position by vm.playbackPosition.collectAsStateWithLifecycle()
    var dragging by remember(s.uri) { mutableStateOf(false) }
    var dragFraction by remember(s.uri) { mutableFloatStateOf(0f) }
    val progress = if (s.durationMs > 0L) (position.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
    val visibleProgress = if (dragging) dragFraction else progress
    val visiblePositionMs = if (dragging) (dragFraction * s.durationMs).toLong() else position

    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = obsidianClock(visiblePositionMs),
            modifier = Modifier.width(58.dp),
            color = Color.White.copy(alpha = 0.82f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            style = ObsidianTabular,
            maxLines = 1
        )
        Box(Modifier.weight(1f).height(30.dp)) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(s.durationMs) {
                        detectTapGestures { point ->
                            if (s.durationMs > 0L && size.width > 0) {
                                onInteraction()
                                val fraction = (point.x / size.width).coerceIn(0f, 1f)
                                vm.dispatch(PlayerEvent.SeekTo((fraction * s.durationMs).toLong()))
                            }
                        }
                    }
                    .pointerInput(s.durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { point ->
                                onInteraction()
                                dragging = true
                                dragFraction = if (size.width > 0) (point.x / size.width).coerceIn(0f, 1f) else progress
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                if (size.width > 0) {
                                    dragFraction = (dragFraction + amount / size.width).coerceIn(0f, 1f)
                                    if (s.durationMs > 0L) {
                                        vm.dispatch(PlayerEvent.SeekTo((dragFraction * s.durationMs).toLong()))
                                    }
                                }
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false }
                        )
                    }
            ) {
                val centerY = size.height / 2f
                val trackHeight = 4.dp.toPx()
                drawRoundRect(
                    color = ObsidianEmerald.copy(alpha = 0.12f),
                    topLeft = Offset(0f, centerY - trackHeight * 1.7f),
                    size = Size(size.width, trackHeight * 3.4f),
                    cornerRadius = CornerRadius(trackHeight * 1.7f)
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.16f),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f)
                )
                if (visibleProgress > 0f) {
                    drawRoundRect(
                        color = ObsidianEmerald.copy(alpha = 0.22f),
                        topLeft = Offset(0f, centerY - trackHeight),
                        size = Size(size.width * visibleProgress, trackHeight * 2f),
                        cornerRadius = CornerRadius(trackHeight)
                    )
                    drawRoundRect(
                        color = ObsidianEmerald,
                        topLeft = Offset(0f, centerY - trackHeight / 2f),
                        size = Size(size.width * visibleProgress, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f)
                    )
                    drawCircle(
                        color = ObsidianEmerald.copy(alpha = 0.35f),
                        radius = 9.dp.toPx(),
                        center = Offset(size.width * visibleProgress, centerY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 5.dp.toPx(),
                        center = Offset(size.width * visibleProgress, centerY)
                    )
                }
            }
            if (dragging) {
                Text(
                    text = obsidianClock((dragFraction * s.durationMs).toLong()),
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = (-16).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xF20B1016))
                        .border(BorderStroke(1.dp, ObsidianEmerald.copy(alpha = 0.35f)), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    color = ObsidianEmerald,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    style = ObsidianTabular,
                    maxLines = 1
                )
            }
        }
        Text(
            text = obsidianClock(s.durationMs),
            modifier = Modifier.width(58.dp),
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            style = ObsidianTabular,
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

@Composable
private fun ObsidianSpeedPill(speed: Float, onClick: () -> Unit) {
    Box(
        Modifier.height(34.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), CircleShape)
            .obsidianNoRippleClickable(onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = obsidianSpeedLabel(speed),
            color = ObsidianEmerald,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            style = ObsidianTabular,
            maxLines = 1
        )
    }
}

@Composable
private fun ObsidianDockIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), CircleShape)
            .obsidianNoRippleClickable(onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = Color.White.copy(alpha = 0.94f), modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun ObsidianPlayButton(playing: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(66.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(66.dp).clip(CircleShape)
                .background(ObsidianEmerald.copy(alpha = 0.18f))
        )
        Box(
            Modifier.size(56.dp).clip(CircleShape)
                .background(ObsidianEmerald)
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)), CircleShape)
                .obsidianNoRippleClickable(onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = "تشغيل أو إيقاف",
                tint = Color(0xFF04120D),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

private fun obsidianNextSpeed(current: Float): Float {
    val index = ObsidianSpeedSteps.indexOfFirst { abs(it - current) < 0.05f }
    return ObsidianSpeedSteps[if (index < 0) 0 else (index + 1) % ObsidianSpeedSteps.size]
}

private fun obsidianSpeedLabel(speed: Float): String {
    val rounded = (speed.coerceIn(0.25f, 4f) * 100f).roundToInt() / 100f
    return if (abs(rounded * 10f - rounded.toInt() * 10f) < 0.01f) String.format(Locale.US, "%.1fx", rounded)
    else String.format(Locale.US, "%.2fx", rounded)
}

private fun obsidianClock(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

@Composable
private fun Modifier.obsidianNoRippleClickable(onClick: () -> Unit): Modifier =
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )

@Composable
private fun Modifier.obsidianTrackInteraction(onInteraction: () -> Unit): Modifier {
    val latest = rememberUpdatedState(onInteraction)
    return pointerInput(latest) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed && (!it.previousPressed || it.position != it.previousPosition) }) {
                    latest.value()
                }
            }
        }
    }
}

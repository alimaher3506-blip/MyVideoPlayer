package com.alimaher.myvideoplayer.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val ObsidianEmerald = Color(0xFF2CE6B8)
private val ObsidianEmeraldGlow = Color(0x382CE6B8)
private val ObsidianHairline = Color.White.copy(alpha = 0.14f)
private val ObsidianDockShape = RoundedCornerShape(24.dp)
private val ObsidianTabular = TextStyle(fontFeatureSettings = "tnum")
private val ObsidianGlassBrush = Brush.verticalGradient(listOf(Color(0xFF0B1016), Color(0xFF121A24)))
private val ObsidianTitleBrush = Brush.verticalGradient(listOf(Color(0xD10B1016), Color(0xC2121A24)))
private const val ObsidianDockAlpha = 0.65f
private const val ObsidianDetachedGapDp = 14
private const val ObsidianToolbarDefault = "speed,sleep,screenshot,background,mute,orientation"
private const val ObsidianAutoHideMs = 3_500L
private const val ObsidianSeekCueHoldMs = 1_000L
private const val ObsidianSeekCueStepMs = 10_000L
private val ObsidianSpeedPresets = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
private val ObsidianSleepPresets = listOf(15L, 30L, 45L, 60L, 0L)

private enum class ObsidianSheet { SPEED, SLEEP }

private data class ObsidianToolbarPlan(
    val dockLeft: List<String>,
    val dockRight: List<String>,
    val overflow: List<String>
)

private fun obsidianToolbarPlan(settings: PlayerSettings): ObsidianToolbarPlan {
    val defaults = ObsidianToolbarDefault.split(',')
    val configured = settings.glassToolbarOrder.split(',').map { it.trim() }.filter { it in defaults }.distinct()
    val order = configured + defaults.filterNot(configured::contains)
    val overflow = settings.glassOverflowArrowTools.split(',').map { it.trim() }.filter { it in order }.distinct()
    val dock = order.filter { it !in overflow }
    val leftCount = if (settings.glassToolbarAlignRight) dock.size / 2 else (dock.size + 1) / 2
    return ObsidianToolbarPlan(dock.take(leftCount), dock.drop(leftCount), overflow)
}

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
    onPanelChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var lastTouchAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var backgroundActive by remember { mutableStateOf(false) }
    var rewindVisible by remember { mutableStateOf(false) }
    var forwardVisible by remember { mutableStateOf(false) }
    var rewindTotalMs by remember { mutableLongStateOf(0L) }
    var forwardTotalMs by remember { mutableLongStateOf(0L) }
    var rewindCue by remember { mutableIntStateOf(0) }
    var forwardCue by remember { mutableIntStateOf(0) }
    var rewindSeenAt by remember { mutableLongStateOf(0L) }
    var forwardSeenAt by remember { mutableLongStateOf(0L) }
    var overflowOpen by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<ObsidianSheet?>(null) }

    val notifyInteraction: () -> Unit = {
        lastTouchAt = SystemClock.elapsedRealtime()
        onInteraction()
    }

    val toolbar = remember(
        s.settings.glassToolbarOrder,
        s.settings.glassOverflowArrowTools,
        s.settings.glassToolbarAlignRight
    ) { obsidianToolbarPlan(s.settings) }

    var sleepNowElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(s.sleepTimerEndElapsedMs) {
        val endElapsedMs = s.sleepTimerEndElapsedMs ?: return@LaunchedEffect
        while (true) {
            sleepNowElapsed = SystemClock.elapsedRealtime()
            if (sleepNowElapsed >= endElapsedMs) break
            delay(250L)
        }
    }
    val sleepRemainingMs = s.sleepTimerEndElapsedMs?.let { (it - sleepNowElapsed).coerceAtLeast(0L) }

    LaunchedEffect(activeSheet) { onPanelChanged(activeSheet != null) }
    DisposableEffect(Unit) { onDispose { onPanelChanged(false) } }

    LaunchedEffect(
        s.controlsVisible,
        s.playing,
        s.locked,
        s.sheet,
        captureInProgress,
        lastTouchAt,
        activeSheet
    ) {
        if (s.controlsVisible && s.playing && !s.locked && s.sheet == null && !captureInProgress && activeSheet == null) {
            delay(ObsidianAutoHideMs)
            vm.dispatch(PlayerEvent.HideControls)
        }
    }

    LaunchedEffect(s.controlsVisible) { if (!s.controlsVisible) overflowOpen = false }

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
            "speed" -> activeSheet = ObsidianSheet.SPEED
            "sleep" -> activeSheet = ObsidianSheet.SLEEP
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
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 22.dp)
            )
        }
        if (activeSideOsd == "BRIGHTNESS" && !s.locked && !captureInProgress) {
            ObsidianVerticalPill(
                icon = Icons.Default.BrightnessHigh,
                progress = s.brightness,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 22.dp)
            )
        }

        AnimatedVisibility(
            visible = rewindVisible && !s.locked && !captureInProgress,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp)
        ) {
            ObsidianWaveRipple(
                forward = false,
                seconds = rewindTotalMs.coerceAtLeast(ObsidianSeekCueStepMs) / 1_000L
            )
        }

        AnimatedVisibility(
            visible = forwardVisible && !s.locked && !captureInProgress,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
        ) {
            ObsidianWaveRipple(
                forward = true,
                seconds = forwardTotalMs.coerceAtLeast(ObsidianSeekCueStepMs) / 1_000L
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            ObsidianTopHud(
                title = s.title,
                onBack = { notifyInteraction(); onBack() },
                onInteraction = notifyInteraction
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ObsidianControlDock(
                s = s,
                vm = vm,
                toolbar = toolbar,
                backgroundActive = backgroundActive,
                sleepRemainingMs = sleepRemainingMs,
                overflowOpen = overflowOpen,
                onOverflowToggle = { notifyInteraction(); overflowOpen = !overflowOpen },
                onTool = handleTool,
                onLock = { notifyInteraction(); vm.dispatch(PlayerEvent.Lock) },
                onInteraction = notifyInteraction
            )
        }
    }

    when (activeSheet) {
        ObsidianSheet.SPEED -> ObsidianSpeedSheet(
            speed = s.speed,
            onSpeed = { vm.dispatch(PlayerEvent.SetSpeed(it)) },
            onDismiss = { activeSheet = null }
        )
        ObsidianSheet.SLEEP -> ObsidianSleepSheet(
            remainingMs = sleepRemainingMs,
            onSetMinutes = { minutes ->
                vm.dispatch(PlayerEvent.SetSleepTimer(minutes * 60_000L))
                vm.feedbackForUi(if (minutes == 0L) "تم إيقاف مؤقت النوم" else "مؤقت النوم: $minutes دقيقة")
            },
            onDismiss = { activeSheet = null }
        )
        null -> Unit
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ObsidianTopHud(title: String, onBack: () -> Unit, onInteraction: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 14.dp)
            .padding(horizontal = 14.dp)
            .obsidianTrackInteraction(onInteraction)
    ) {
        Row(
            Modifier.align(Alignment.Center)
                .clip(CircleShape)
                .background(ObsidianTitleBrush)
                .border(BorderStroke(1.dp, ObsidianHairline), CircleShape)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = title,
                modifier = Modifier.widthIn(max = 220.dp).basicMarquee(iterations = Int.MAX_VALUE),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
        Box(
            Modifier.align(Alignment.CenterEnd)
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)), CircleShape)
                .obsidianNoRippleClickable(onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ArrowForward, "رجوع", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ObsidianControlDock(
    s: PlayerUiState.Ready,
    vm: PlayerViewModel,
    toolbar: ObsidianToolbarPlan,
    backgroundActive: Boolean,
    sleepRemainingMs: Long?,
    overflowOpen: Boolean,
    onOverflowToggle: () -> Unit,
    onTool: (String) -> Unit,
    onLock: () -> Unit,
    onInteraction: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(
            visible = overflowOpen,
            enter = fadeIn(tween(140)) + expandVertically(tween(160)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(140))
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ObsidianOverflowPill(
                    tools = toolbar.overflow,
                    s = s,
                    backgroundActive = backgroundActive,
                    sleepRemainingMs = sleepRemainingMs,
                    onTool = onTool
                )
                Spacer(Modifier.height(ObsidianDetachedGapDp.dp))
            }
        }

        Column(
            Modifier.fillMaxWidth()
                .clip(ObsidianDockShape)
                .background(brush = ObsidianGlassBrush, alpha = ObsidianDockAlpha)
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), ObsidianDockShape)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .obsidianTrackInteraction(onInteraction)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column {
                    ObsidianSeekRow(s = s, vm = vm, onInteraction = onInteraction)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().height(62.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            toolbar.dockLeft.forEach { tool ->
                                ObsidianDockTool(tool, s, backgroundActive, sleepRemainingMs, onTool)
                            }
                        }
                        ObsidianCenterPill(
                            playing = s.playing,
                            onPrevious = { onInteraction(); vm.dispatch(PlayerEvent.Previous) },
                            onPlayPause = { onInteraction(); vm.dispatch(PlayerEvent.TogglePlay) },
                            onNext = { onInteraction(); vm.dispatch(PlayerEvent.Next) }
                        )
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            toolbar.dockRight.forEach { tool ->
                                ObsidianDockTool(tool, s, backgroundActive, sleepRemainingMs, onTool)
                            }
                            ObsidianGlassToolButton(
                                icon = Icons.Default.LockOpen,
                                description = "قفل الشاشة",
                                active = s.locked,
                                onClick = onLock
                            )
                            ObsidianGlassToolButton(
                                icon = Icons.Default.KeyboardArrowUp,
                                description = "أدوات إضافية",
                                active = overflowOpen,
                                onClick = onOverflowToggle
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ObsidianCenterPill(
    playing: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        Modifier
            .shadow(elevation = 10.dp, shape = CircleShape)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ObsidianPillIcon(Icons.Default.SkipPrevious, "السابق", onPrevious)
        ObsidianPlayButton(playing = playing, onClick = onPlayPause)
        ObsidianPillIcon(Icons.Default.SkipNext, "التالي", onNext)
    }
}

@Composable
private fun ObsidianPillIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.06f))
            .obsidianNoRippleClickable(onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun ObsidianPlayButton(playing: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(ObsidianEmerald.copy(alpha = 0.16f)))
        Box(
            Modifier.size(52.dp).clip(CircleShape)
                .background(ObsidianEmerald)
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)), CircleShape)
                .obsidianNoRippleClickable(onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = "تشغيل أو إيقاف",
                tint = Color(0xFF04120D),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun ObsidianOverflowPill(
    tools: List<String>,
    s: PlayerUiState.Ready,
    backgroundActive: Boolean,
    sleepRemainingMs: Long?,
    onTool: (String) -> Unit
) {
    Column(
        Modifier.clip(CircleShape)
            .background(brush = ObsidianGlassBrush, alpha = 0.92f)
            .border(BorderStroke(1.dp, ObsidianEmerald.copy(alpha = 0.28f)), CircleShape)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (tools.isEmpty()) {
            Text(
                text = "لا أدوات إضافية",
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp,
                maxLines = 1
            )
        } else {
            tools.forEach { tool ->
                ObsidianDockTool(tool, s, backgroundActive, sleepRemainingMs, onTool)
            }
        }
    }
}

@Composable
private fun ObsidianDockTool(
    tool: String,
    s: PlayerUiState.Ready,
    backgroundActive: Boolean,
    sleepRemainingMs: Long?,
    onTool: (String) -> Unit
) {
    when (tool) {
        "speed" -> ObsidianValuePill(
            text = obsidianSpeedLabel(s.speed),
            active = abs(s.speed - 1f) > 0.01f
        ) { onTool("speed") }
        "sleep" -> if (sleepRemainingMs != null) {
            ObsidianValuePill(text = obsidianCountdown(sleepRemainingMs), active = true) { onTool("sleep") }
        } else {
            ObsidianGlassToolButton(Icons.Default.Timer, "مؤقت النوم", onClick = { onTool("sleep") })
        }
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
private fun ObsidianValuePill(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(36.dp).clip(CircleShape)
            .background(if (active) ObsidianEmeraldGlow else Color.White.copy(alpha = 0.08f))
            .border(BorderStroke(1.dp, if (active) ObsidianEmerald else Color.White.copy(alpha = 0.14f)), CircleShape)
            .obsidianNoRippleClickable(onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) ObsidianEmerald else Color.White.copy(alpha = 0.95f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            style = ObsidianTabular,
            maxLines = 1
        )
    }
}

@Composable
private fun ObsidianWaveRipple(forward: Boolean, seconds: Long) {
    val wave = remember { Animatable(0f) }
    LaunchedEffect(seconds, forward) {
        wave.snapTo(0f)
        wave.animateTo(1f, tween(560))
    }
    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            drawCircle(color = Color.White.copy(alpha = 0.10f), radius = radius)
            repeat(2) { layer ->
                val phase = (wave.value + layer * 0.34f) % 1f
                drawCircle(
                    color = ObsidianEmerald.copy(alpha = (1f - phase) * 0.5f),
                    radius = radius * (0.62f + phase * 0.36f),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (forward) {
                Text(
                    text = "$seconds",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    style = ObsidianTabular,
                    maxLines = 1
                )
                Icon(Icons.Default.FastForward, "تقديم", tint = ObsidianEmerald, modifier = Modifier.size(22.dp))
            } else {
                Icon(Icons.Default.FastRewind, "ترجيع", tint = ObsidianEmerald, modifier = Modifier.size(22.dp))
                Text(
                    text = "$seconds",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    style = ObsidianTabular,
                    maxLines = 1
                )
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

    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = obsidianClock(visiblePositionMs),
            modifier = Modifier.width(56.dp),
            color = ObsidianEmerald,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            style = ObsidianTabular,
            maxLines = 1
        )
        Box(Modifier.weight(1f).height(28.dp)) {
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
            modifier = Modifier.width(56.dp),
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
private fun ObsidianSheetChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier.height(38.dp).clip(CircleShape)
            .background(if (selected) ObsidianEmeraldGlow else Color.White.copy(alpha = 0.07f))
            .border(BorderStroke(1.dp, if (selected) ObsidianEmerald else Color.White.copy(alpha = 0.14f)), CircleShape)
            .obsidianNoRippleClickable(onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) ObsidianEmerald else Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            style = ObsidianTabular,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ObsidianSpeedSheet(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    var draft by remember(speed) { mutableFloatStateOf(speed.coerceIn(0.25f, 3f)) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF0B1016),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "سرعة التشغيل",
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    obsidianSpeedLabel(draft),
                    color = ObsidianEmerald,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    style = ObsidianTabular
                )
            }
            Slider(
                value = draft,
                onValueChange = {
                    draft = it
                    onSpeed(it)
                },
                valueRange = 0.25f..3f,
                colors = SliderDefaults.colors(
                    thumbColor = ObsidianEmerald,
                    activeTrackColor = ObsidianEmerald,
                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                )
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("0.25x", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp, style = ObsidianTabular)
                Spacer(Modifier.weight(1f))
                Text("3.0x", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp, style = ObsidianTabular)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ObsidianSpeedPresets.forEach { preset ->
                    ObsidianSheetChip(
                        label = obsidianSpeedLabel(preset),
                        selected = abs(draft - preset) < 0.01f,
                        modifier = Modifier.weight(1f)
                    ) {
                        draft = preset
                        onSpeed(preset)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ObsidianSleepSheet(remainingMs: Long?, onSetMinutes: (Long) -> Unit, onDismiss: () -> Unit) {
    var minutes by remember { mutableFloatStateOf(((remainingMs ?: 900_000L) / 60_000f).coerceIn(5f, 120f)) }
    val selectedMinutes = minutes.roundToInt().toLong()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF0B1016),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "مؤقت النوم",
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (remainingMs == null) "معطل" else obsidianCountdown(remainingMs),
                    color = ObsidianEmerald,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    style = ObsidianTabular
                )
            }
            Slider(
                value = minutes,
                onValueChange = { minutes = it },
                onValueChangeFinished = { onSetMinutes(selectedMinutes) },
                valueRange = 5f..120f,
                colors = SliderDefaults.colors(
                    thumbColor = ObsidianEmerald,
                    activeTrackColor = ObsidianEmerald,
                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                )
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("5m", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp, style = ObsidianTabular)
                Spacer(Modifier.weight(1f))
                Text("120m", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp, style = ObsidianTabular)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ObsidianSleepPresets.forEach { preset ->
                    ObsidianSheetChip(
                        label = if (preset == 0L) "إيقاف" else "${preset}m",
                        selected = preset != 0L && selectedMinutes == preset,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (preset == 0L) onSetMinutes(0L)
                        else {
                            minutes = preset.toFloat()
                            onSetMinutes(preset)
                        }
                        onDismiss()
                    }
                }
            }
        }
    }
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

private fun obsidianCountdown(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    return String.format(Locale.US, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L)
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

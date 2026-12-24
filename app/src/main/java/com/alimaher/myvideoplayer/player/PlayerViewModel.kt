package com.alimaher.myvideoplayer.player

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.alimaher.myvideoplayer.player.service.PlayerPlaybackService
import com.alimaher.myvideoplayer.Video
import com.alimaher.myvideoplayer.R
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor

sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data object Empty : PlayerUiState
    data class PermissionRequired(val rationale: Boolean) : PlayerUiState
    data class Error(val message: String, val retryable: Boolean = true) : PlayerUiState
    data class Ready(
        val uri: Uri,
        val title: String,
        val playing: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val bufferedMs: Long = 0,
        val controlsVisible: Boolean = true,
        val locked: Boolean = false,
        val speed: Float = 1f,
        val aspectMode: String = "fit",
        val muted: Boolean = false,
        val nightDim: Float = 0f,
        val mirror: Boolean = false,
        val orientationLocked: Boolean = false,
        val brightness: Float = 0.5f,
        val volume: Float = 0.5f,
        val sheet: PlayerSheet? = null,
        val loopA: Long? = null,
        val loopB: Long? = null,
        val message: String? = null,
        val settings: PlayerSettings = PlayerSettings()
    ) : PlayerUiState
}

enum class PlayerSheet { MENU, QUEUE, SUBTITLES, TRACKS, SPEED, ASPECT, SETTINGS, EQUALIZER, FILE_INFO }
sealed interface PlayerEffect {
    data class Toast(val text: String) : PlayerEffect
    data object RequestPip : PlayerEffect
    data object MoveToBackground : PlayerEffect
    data class SetOrientation(val landscape: Boolean) : PlayerEffect
    data class SetWindowBrightness(val value: Float) : PlayerEffect
    data class SetSystemVolume(val value: Float) : PlayerEffect
}

sealed interface PlayerEvent {
    data class Open(val uri: Uri, val title: String) : PlayerEvent
    data class SetQueue(val items: List<Video>, val selectedUri: String) : PlayerEvent
    data object Retry : PlayerEvent
    data object TogglePlay : PlayerEvent
    data object Previous : PlayerEvent
    data object Next : PlayerEvent
    data object ToggleControls : PlayerEvent
    data object Lock : PlayerEvent
    data object Unlock : PlayerEvent
    data object Back : PlayerEvent
    data class SeekTo(val positionMs: Long) : PlayerEvent
    data class SeekBy(val amountMs: Long) : PlayerEvent
    data class SetSpeed(val speed: Float) : PlayerEvent
    data class SetAspect(val mode: String) : PlayerEvent
    data class SetSheet(val sheet: PlayerSheet?) : PlayerEvent
    data class ToggleSetting(val name: String, val value: Boolean) : PlayerEvent
    data class SetNight(val value: Float) : PlayerEvent
    data class SetMirror(val value: Boolean) : PlayerEvent
    data class SetBrightness(val value: Float) : PlayerEvent
    data class SetVolume(val value: Float) : PlayerEvent
    data class SetTimeout(val valueMs: Int) : PlayerEvent
    data class SetDoubleTapInterval(val valueMs: Int) : PlayerEvent
    data class SetLongPressSpeed(val value: Float) : PlayerEvent
    data class SetSeekStep(val valueMs: Int) : PlayerEvent
    data class SetNightDimAmount(val value: Float) : PlayerEvent
    data class SetEqualizerBand(val band: Short, val level: Short) : PlayerEvent
    data class ReplaceMedia(val mediaItem: MediaItem) : PlayerEvent
    data class Notify(val message: String) : PlayerEvent
    data object MarkLoop : PlayerEvent
    data object ClearLoop : PlayerEvent
    data object ToggleMute : PlayerEvent
    data object ToggleRepeat : PlayerEvent
    data object TogglePip : PlayerEvent
    data object ToggleBackground : PlayerEvent
    data object ToggleOrientation : PlayerEvent
    data object CaptureFrame : PlayerEvent
    data object Cast : PlayerEvent
    data object ResetSettings : PlayerEvent
}

@UnstableApi
class PlayerViewModel(application: Application, private val savedStateHandle: SavedStateHandle) : AndroidViewModel(application) {
    private val useCases = PlayerUseCases(application)
    private val _state = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val state = _state.asStateFlow()
    private val _effects = MutableSharedFlow<PlayerEffect>(extraBufferCapacity = 8)
    val effects = _effects.asSharedFlow()
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var currentUri: Uri? = null
    private var currentTitle = ""
    private var settings = PlayerSettings()
    private var queue: List<Video> = emptyList()
    private val handler = Handler(Looper.getMainLooper())
    private var controlsRunnable: Runnable? = null
    private var positionRunnable: Runnable? = null
    private var lastResumeWriteMs = 0L
    private val mainExecutor = Executor { command -> handler.post(command) }
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { syncFromPlayer(player) }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val uri = mediaItem?.localConfiguration?.uri ?: return
            val title = mediaItem.mediaMetadata.title?.toString() ?: uri.lastPathSegment.orEmpty()
            saveResume()
            currentUri = uri; currentTitle = title
            savedStateHandle["player_uri"] = uri.toString(); savedStateHandle["player_title"] = title
            ready()?.let { setState(it.copy(uri = uri, title = title, positionMs = 0L)) }
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY && settings.audioEffectsEnabled && !PlayerPlaybackService.configureEqualizer(true)) {
                viewModelScope.launch(Dispatchers.IO) {
                    val current = useCases.loadSettings()
                    useCases.updateSettings({ it.copy(audioEffectsEnabled = false) }, current)
                }
                feedback(text(R.string.player_audio_unsupported))
            }
        }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _state.value = PlayerUiState.Error(error.message ?: text(R.string.player_error_playback))
        }
    }

    init {
        viewModelScope.launch {
            useCases.observeSettings().collect { value ->
                val previous = settings
                settings = value
                val s = _state.value
                if (s is PlayerUiState.Ready) {
                    _state.value = s.copy(settings = value, speed = if (value.rememberSpeed) value.speed else s.speed, mirror = if (value.mirrorEnabled) s.mirror else false, nightDim = if (value.nightLayerEnabled) s.nightDim else 0f)
                    controller?.playbackParameters = PlaybackParameters((if (value.rememberSpeed) value.speed else s.speed).coerceIn(.25f, 4f))
                    controller?.repeatMode = if (value.repeatEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    if (previous.audioEffectsEnabled != value.audioEffectsEnabled && !PlayerPlaybackService.configureEqualizer(value.audioEffectsEnabled) && value.audioEffectsEnabled) {
                        feedback(text(R.string.player_audio_unsupported))
                        viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(audioEffectsEnabled = false) }, current) }
                    }
                    if (!value.autoHideControls) cancelAutoHide() else scheduleAutoHide()
                }
            }
        }
        val savedUri = savedStateHandle.get<String>("player_uri")
        if (savedUri != null) open(Uri.parse(savedUri), savedStateHandle["player_title"] ?: "")
    }

    fun dispatch(event: PlayerEvent) {
        when (event) {
            is PlayerEvent.Open -> open(event.uri, event.title)
            is PlayerEvent.SetQueue -> {
                queue = event.items
                controller?.let { player ->
                    val index = queue.indexOfFirst { it.uri.toString() == event.selectedUri }.coerceAtLeast(0)
                    val selected = ready()?.positionMs ?: 0L
                    if (queue.isNotEmpty()) player.setMediaItems(queue.map(::mediaItemForVideo), index, selected)
                }
            }
            PlayerEvent.Retry -> currentUri?.let { open(it, currentTitle) }
            PlayerEvent.TogglePlay -> controller?.let { if (it.isPlaying) it.pause() else it.play(); showControls() }
            PlayerEvent.Previous -> controller?.let { it.seekToPreviousMediaItem(); showControls() }
            PlayerEvent.Next -> controller?.let { it.seekToNextMediaItem(); showControls() }
            PlayerEvent.ToggleControls -> { val s = ready() ?: return; setState(s.copy(controlsVisible = !s.controlsVisible)); if (s.controlsVisible) cancelAutoHide() else showControls() }
            PlayerEvent.Lock -> ready()?.let { setState(it.copy(locked = true, controlsVisible = false)) }
            PlayerEvent.Unlock -> ready()?.let { setState(it.copy(locked = false, controlsVisible = true)); showControls() }
            PlayerEvent.Back -> { saveResume(); controller?.pause() }
            is PlayerEvent.SeekTo -> seek(event.positionMs)
            is PlayerEvent.SeekBy -> controller?.let { seek(it.currentPosition + event.amountMs) }
            is PlayerEvent.SetSpeed -> setSpeed(event.speed)
            is PlayerEvent.SetAspect -> { val s = ready() ?: return; val mode = event.mode.takeIf { it in setOf("fit", "fill", "zoom") } ?: "fit"; setState(s.copy(aspectMode = mode)); viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(aspectMode = if (it.rememberAspect) mode else it.aspectMode) }, current); saveResume() }; showControls() }
            is PlayerEvent.SetSheet -> { val s = ready() ?: return; setState(s.copy(sheet = event.sheet, controlsVisible = true)); if (event.sheet == null) showControls() else cancelAutoHide() }
            is PlayerEvent.ToggleSetting -> updateSetting(event.name, event.value)
            is PlayerEvent.SetNight -> if (settings.nightLayerEnabled) { ready()?.let { setState(it.copy(nightDim = event.value.coerceIn(0f, .7f))) }; showControls() } else feedback(text(R.string.player_night_disabled))
            is PlayerEvent.SetMirror -> if (settings.mirrorEnabled) { ready()?.let { setState(it.copy(mirror = event.value)) }; showControls() } else feedback(text(R.string.player_mirror_disabled))
            is PlayerEvent.SetBrightness -> { val value = event.value.coerceIn(.05f, 1f); ready()?.let { setState(it.copy(brightness = value)) }; _effects.tryEmit(PlayerEffect.SetWindowBrightness(value)) }
            is PlayerEvent.SetVolume -> { val value = event.value.coerceIn(0f, 1f); controller?.volume = 1f; ready()?.let { setState(it.copy(volume = value, muted = false)) }; _effects.tryEmit(PlayerEffect.SetSystemVolume(value)) }
            is PlayerEvent.SetTimeout -> viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(controlsTimeoutMs = event.valueMs.coerceIn(1_000, 15_000)) }, current) }
            is PlayerEvent.SetDoubleTapInterval -> viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(doubleTapSeekMs = event.valueMs.coerceIn(1_000, 60_000)) }, current) }
            is PlayerEvent.SetLongPressSpeed -> viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(longPressSpeedValue = event.value.coerceIn(1.25f, 4f)) }, current) }
            is PlayerEvent.SetSeekStep -> viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(seekStepMs = event.valueMs.coerceIn(1_000, 60_000)) }, current) }
            is PlayerEvent.SetNightDimAmount -> viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(nightDimAmount = event.value.coerceIn(.1f, .7f)) }, current) }
            is PlayerEvent.SetEqualizerBand -> if (!PlayerPlaybackService.changeEqualizerBand(event.band, event.level)) feedback(text(R.string.player_equalizer_band_error))
            is PlayerEvent.ReplaceMedia -> controller?.let { player -> player.setMediaItem(event.mediaItem, player.currentPosition); player.prepare(); player.play() }
            is PlayerEvent.Notify -> feedback(event.message)
            PlayerEvent.MarkLoop -> { markLoop(); showControls() }
            PlayerEvent.ClearLoop -> { val s = ready() ?: return; setState(s.copy(loopA = null, loopB = null, message = text(R.string.player_ab_cleared))); showControls() }
            PlayerEvent.ToggleMute -> { val s = ready() ?: return; val muted = !s.muted; controller?.volume = if (muted) 0f else 1f; setState(s.copy(muted = muted)); showControls() }
            PlayerEvent.ToggleRepeat -> { val s = ready() ?: return; val enabled = !s.settings.repeatEnabled; viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(repeatEnabled = enabled) }, current) }; controller?.repeatMode = if (enabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; showControls() }
            PlayerEvent.TogglePip -> if (!settings.pipEnabled) feedback(text(R.string.player_pip_disabled)) else { _effects.tryEmit(PlayerEffect.RequestPip); showControls() }
            PlayerEvent.ToggleBackground -> if (!settings.backgroundPlaybackEnabled) feedback(text(R.string.player_background_disabled)) else _effects.tryEmit(PlayerEffect.MoveToBackground)
            PlayerEvent.ToggleOrientation -> if (!settings.orientationLockEnabled) feedback(text(R.string.player_orientation_disabled)) else { val s = ready() ?: return; _effects.tryEmit(PlayerEffect.SetOrientation(!s.orientationLocked)); setState(s.copy(orientationLocked = !s.orientationLocked)) }
            PlayerEvent.CaptureFrame -> feedback(text(R.string.player_capture_denied))
            PlayerEvent.Cast -> { feedback(text(R.string.player_cast_unavailable)); showControls() }
            PlayerEvent.ResetSettings -> viewModelScope.launch(Dispatchers.IO) { useCases.resetSettings(); feedback(text(R.string.player_settings_reset)) }
        }
    }

    private fun open(uri: Uri, title: String) {
        if (uri.toString().isBlank()) { _state.value = PlayerUiState.Empty; return }
        currentUri = uri; currentTitle = title
        savedStateHandle["player_uri"] = uri.toString(); savedStateHandle["player_title"] = title
        cancelAutoHide(); _state.value = PlayerUiState.Loading
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openFileDescriptor(uri, "r")?.use { } ?: throw java.io.FileNotFoundException(uri.toString())
                }
                settings = useCases.loadSettings()
                val playback = withContext(Dispatchers.IO) { useCases.loadResume(uri.toString()).first() }
                val token = SessionToken(getApplication(), ComponentName(getApplication(), PlayerPlaybackService::class.java))
                controllerFuture?.let { MediaController.releaseFuture(it) }
                controllerFuture = MediaController.Builder(getApplication(), token).buildAsync().also { future ->
                    future.addListener({
                        try {
                            controller = future.get().also { c ->
                                c.removeListener(listener); c.addListener(listener)
                                val startIndex = queue.indexOfFirst { it.uri == uri }.coerceAtLeast(0)
                                if (queue.isNotEmpty()) c.setMediaItems(queue.map(::mediaItemForVideo), startIndex, if (settings.rememberPosition) playback.positionMs else 0L)
                                else c.setMediaItem(MediaItem.fromUri(uri), if (settings.rememberPosition) playback.positionMs else 0L)
                                c.prepare(); c.playWhenReady = true
                                c.playbackParameters = PlaybackParameters(if (settings.rememberSpeed) playback.speed else 1f)
                                c.repeatMode = if (settings.repeatEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                                val ready = PlayerUiState.Ready(uri, title, playing = true, positionMs = if (settings.rememberPosition) playback.positionMs else 0L, speed = if (settings.rememberSpeed) playback.speed else 1f, aspectMode = if (settings.rememberAspect) playback.aspectMode else "fit", brightness = if (settings.rememberBrightness) playback.brightness else .5f, settings = settings)
                                if (settings.rememberBrightness) _effects.tryEmit(PlayerEffect.SetWindowBrightness(playback.brightness))
                                _state.value = ready; showControls()
                                startPositionUpdates()
                            }
                        } catch (e: Exception) { _state.value = PlayerUiState.Error(e.message ?: text(R.string.player_session_error)) }
                    }, mainExecutor)
                }
            } catch (e: SecurityException) {
                _state.value = PlayerUiState.PermissionRequired(rationale = true)
            } catch (e: Exception) { _state.value = PlayerUiState.Error(e.message ?: text(R.string.player_settings_load_error)) }
        }
    }

    private fun syncFromPlayer(player: Player) {
        val s = ready() ?: return
        val position = player.currentPosition.coerceAtLeast(0)
        if (s.playing && !player.isPlaying) saveResume()
        if (s.loopA != null && s.loopB != null && position >= s.loopB) player.seekTo(s.loopA)
        setState(s.copy(playing = player.isPlaying, positionMs = position, durationMs = player.duration.coerceAtLeast(0), bufferedMs = player.bufferedPosition.coerceAtLeast(0), speed = player.playbackParameters.speed))
        if (player.isPlaying != s.playing && player.isPlaying) scheduleAutoHide()
    }
    private fun seek(value: Long) {
        val player = controller ?: return
        val max = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val pos = value.coerceIn(0L, max); player.seekTo(pos); val s = ready() ?: return; setState(s.copy(positionMs = pos)); showControls()
    }
    private fun setSpeed(value: Float) {
        val speed = value.coerceIn(.25f, 4f); controller?.playbackParameters = PlaybackParameters(speed)
        ready()?.let { setState(it.copy(speed = speed)) }
        if (settings.rememberSpeed) viewModelScope.launch(Dispatchers.IO) { val current = useCases.loadSettings(); useCases.updateSettings({ it.copy(speed = speed) }, current); saveResume() }
        showControls()
    }
    private fun markLoop() {
        val s = ready() ?: return
        if (!s.settings.abLoopEnabled) { feedback(text(R.string.player_ab_disabled)); return }
        when { s.loopA == null -> setState(s.copy(loopA = s.positionMs, message = text(R.string.player_ab_set_a))); s.loopB == null -> { if (s.positionMs <= s.loopA) { feedback(text(R.string.player_ab_order_error)); return }; setState(s.copy(loopB = s.positionMs, message = text(R.string.player_ab_set_b))) }; else -> { setState(s.copy(loopA = null, loopB = null, message = text(R.string.player_ab_cleared))) } }
    }
    private fun updateSetting(name: String, value: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = useCases.loadSettings().also { settings = it }
            if (name == "audioEffectsEnabled") {
                val available = PlayerPlaybackService.configureEqualizer(value)
                if (value && !available) {
                    useCases.updateSettings({ it.copy(audioEffectsEnabled = false) }, current)
                    feedback(text(R.string.player_audio_unsupported))
                    return@launch
                }
            }
            useCases.updateSettings({ s -> when (name) {
                "autoHideControls" -> s.copy(autoHideControls = value)
                "doubleTapSeek" -> s.copy(doubleTapSeek = value)
                "edgeVolumeGesture" -> s.copy(edgeVolumeGesture = value)
                "edgeBrightnessGesture" -> s.copy(edgeBrightnessGesture = value)
                "longPressSpeed" -> s.copy(longPressSpeed = value)
                "rememberPosition" -> s.copy(rememberPosition = value)
                "rememberBrightness" -> s.copy(rememberBrightness = value)
                "rememberSpeed" -> s.copy(rememberSpeed = value)
                "rememberAspect" -> s.copy(rememberAspect = value)
                "mirrorEnabled" -> s.copy(mirrorEnabled = value)
                "orientationLockEnabled" -> s.copy(orientationLockEnabled = value)
                "backgroundPlaybackEnabled" -> s.copy(backgroundPlaybackEnabled = value)
                "pipEnabled" -> s.copy(pipEnabled = value)
                "abLoopEnabled" -> s.copy(abLoopEnabled = value)
                "nightLayerEnabled" -> s.copy(nightLayerEnabled = value)
                "screenshotEnabled" -> s.copy(screenshotEnabled = value)
                "audioEffectsEnabled" -> s.copy(audioEffectsEnabled = value)
                "repeatEnabled" -> s.copy(repeatEnabled = value)
                else -> s
            } }, current)
            if (name == "repeatEnabled") controller?.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            if (name == "autoHideControls" && !value) cancelAutoHide()
        }
    }
    private fun saveResume() {
        val uri = currentUri ?: return
        val s = ready() ?: return
        if (!s.settings.rememberPosition && !s.settings.rememberSpeed && !s.settings.rememberAspect && !s.settings.rememberBrightness) return
        viewModelScope.launch(Dispatchers.IO) { useCases.saveResume(uri.toString(), SavedPlayback(if (s.settings.rememberPosition) s.positionMs else 0L, if (s.settings.rememberSpeed) s.speed else 1f, if (s.settings.rememberAspect) s.aspectMode else "fit", if (s.settings.rememberBrightness) s.brightness else .5f)) }
    }
    private fun ready(): PlayerUiState.Ready? = _state.value as? PlayerUiState.Ready
    private fun mediaItemForVideo(video: Video): MediaItem = MediaItem.Builder().setUri(video.uri).setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(video.name).build()).build()
    private fun setState(value: PlayerUiState.Ready) { _state.value = value }
    private fun feedback(message: String) { _effects.tryEmit(PlayerEffect.Toast(message)); ready()?.let { setState(it.copy(message = message)) } }
    private fun showControls() { ready()?.let { if (!it.locked) setState(it.copy(controlsVisible = true)) }; scheduleAutoHide() }
    private fun scheduleAutoHide() {
        cancelAutoHide(); val s = ready() ?: return
        if (!settings.autoHideControls || !s.playing || s.sheet != null || s.locked) return
        controlsRunnable = Runnable { ready()?.let { if (it.playing && it.sheet == null && !it.locked) setState(it.copy(controlsVisible = false)) } }
        handler.postDelayed(controlsRunnable!!, settings.controlsTimeoutMs.toLong())
    }
    private fun cancelAutoHide() { controlsRunnable?.let(handler::removeCallbacks); controlsRunnable = null }

    private fun startPositionUpdates() {
        positionRunnable?.let(handler::removeCallbacks)
        positionRunnable = object : Runnable {
            override fun run() {
                controller?.let(::syncFromPlayer)
                controller?.let { if (it.isPlaying && it.currentPosition - lastResumeWriteMs >= 5_000L) { lastResumeWriteMs = it.currentPosition; saveResume() } }
                if (!isCleared) handler.postDelayed(this, 250L)
            }
        }
        handler.post(positionRunnable!!)
    }

    private val isCleared: Boolean get() = viewModelScope.coroutineContext[kotlinx.coroutines.Job]?.isActive != true

    fun mediaPlayer(): Player? = controller
    fun equalizerBands(): List<PlayerPlaybackService.AudioBand> = PlayerPlaybackService.readEqualizerBands()
    fun feedbackForUi(message: String) = feedback(message)
    private fun text(id: Int): String = getApplication<Application>().getString(id)

    override fun onCleared() {
        cancelAutoHide(); positionRunnable?.let(handler::removeCallbacks); saveResume(); controller?.removeListener(listener); controllerFuture?.let(MediaController::releaseFuture); controller = null
        super.onCleared()
    }
}

package com.alimaher.myvideoplayer.player

import android.app.Application
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.alimaher.myvideoplayer.Video
import com.alimaher.myvideoplayer.R
import com.alimaher.myvideoplayer.player.service.PlayerPlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data object Empty : PlayerUiState
    data class PermissionRequired(val rationale: Boolean) : PlayerUiState
    data class Error(val message: String, val retryable: Boolean = true) : PlayerUiState
    data class Ready(
        val uri: Uri, val title: String, val playing: Boolean = false, val positionMs: Long = 0,
        val durationMs: Long = 0, val bufferedMs: Long = 0, val controlsVisible: Boolean = true,
        val locked: Boolean = false, val speed: Float = 1f, val aspectMode: String = "fit",
        val muted: Boolean = false, val nightDim: Float = 0f, val mirror: Boolean = false,
        val orientationLocked: Boolean = false, val orientationMode: Int = 0, val brightness: Float = 0.5f, val volume: Float = 0.5f,
        val sheet: PlayerSheet? = null, val loopA: Long? = null, val loopB: Long? = null,
        val message: String? = null, val sleepTimerRemainingMs: Long? = null,
        val sleepTimerEndElapsedMs: Long? = null,
        val settings: PlayerSettings = PlayerSettings()
    ) : PlayerUiState
}

enum class PlayerSheet { MENU, QUEUE, SUBTITLES, TRACKS, SPEED, SLEEP, ASPECT, SETTINGS, EQUALIZER, FILE_INFO }
sealed interface PlayerEffect {
    data class Toast(val text: String) : PlayerEffect
    data object RequestPip : PlayerEffect
    data object MoveToBackground : PlayerEffect
    data class SetOrientation(val mode: Int) : PlayerEffect
    data class SetWindowBrightness(val value: Float) : PlayerEffect
    data class SetSystemVolume(val value: Float) : PlayerEffect
    data object ExitPlayer : PlayerEffect
}

sealed interface PlayerEvent {
    data class Open(val uri: Uri, val title: String) : PlayerEvent
    data class SetQueue(val items: List<Video>, val selectedUri: String) : PlayerEvent
    data object Retry : PlayerEvent; data object TogglePlay : PlayerEvent; data object Previous : PlayerEvent; data object Next : PlayerEvent
    data object ToggleControls : PlayerEvent; data object HideControls : PlayerEvent; data object Lock : PlayerEvent; data object Unlock : PlayerEvent; data object Back : PlayerEvent
    data class SeekTo(val positionMs: Long) : PlayerEvent; data class SeekBy(val amountMs: Long) : PlayerEvent; data class SetSpeed(val speed: Float) : PlayerEvent
    data class SetAspect(val mode: String) : PlayerEvent; data class SetSheet(val sheet: PlayerSheet?) : PlayerEvent; data class ToggleSetting(val name: String, val value: Boolean) : PlayerEvent
    data class SetNight(val value: Float) : PlayerEvent; data class SetMirror(val value: Boolean) : PlayerEvent; data class SetBrightness(val value: Float) : PlayerEvent; data class SetVolume(val value: Float) : PlayerEvent
    data class SetTimeout(val valueMs: Int) : PlayerEvent; data class SetDoubleTapInterval(val valueMs: Int) : PlayerEvent; data class SetLongPressSpeed(val value: Float) : PlayerEvent; data class SetSeekStep(val valueMs: Int) : PlayerEvent; data class SetNightDimAmount(val value: Float) : PlayerEvent
    data class SetSleepTimer(val valueMs: Long) : PlayerEvent
    data object SleepTimerFinished : PlayerEvent
    data class SetEqualizerBand(val band: Short, val level: Short) : PlayerEvent; data class ReplaceMedia(val mediaItem: MediaItem) : PlayerEvent; data class Notify(val message: String) : PlayerEvent
    data object MarkLoop : PlayerEvent; data object ClearLoop : PlayerEvent; data object ToggleMute : PlayerEvent; data object ToggleRepeat : PlayerEvent; data object TogglePip : PlayerEvent; data object ToggleBackground : PlayerEvent; data object ToggleOrientation : PlayerEvent; data object CaptureFrame : PlayerEvent; data object Cast : PlayerEvent; data object ResetSettings : PlayerEvent
}

@UnstableApi
class PlayerViewModel(application: Application, private val savedStateHandle: SavedStateHandle) : AndroidViewModel(application) {
    private val useCases = PlayerUseCases(application)
    private val playerPreferences = PlayerPreferencesRepository(application)
    val playerUiStyle: Flow<Int> = playerPreferences.playerUiStyle
    val hasChosenPlayerStyle: Flow<Boolean> = playerPreferences.hasChosenPlayerStyle
    private val _state = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val state = _state.asStateFlow()
    private val _playbackPosition = MutableStateFlow(0L)
    val playbackPosition = _playbackPosition.asStateFlow()
    private val _effects = MutableSharedFlow<PlayerEffect>(extraBufferCapacity = 8)
    val effects = _effects.asSharedFlow()
    private var controller: ExoPlayer? = null
    private var currentUri: Uri? = null
    private var currentTitle = ""
    private var settings = PlayerSettings()
    private var queue: List<Video> = emptyList()
    private val handler = Handler(Looper.getMainLooper())
    private var controlsRunnable: Runnable? = null
    private var positionRunnable: Runnable? = null
    private var lastResumeWriteMs = 0L
    private var backgroundPlaybackRequested = false
    private var sleepTimerRunnable: Runnable? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { syncFromPlayer(player) }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                saveResume(controller?.currentPosition?.coerceAtLeast(0L) ?: 0L)
            }
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val uri = mediaItem?.localConfiguration?.uri ?: return
            saveResume(_playbackPosition.value)
            _playbackPosition.value = 0L
            currentUri = uri; currentTitle = mediaItem.mediaMetadata.title?.toString() ?: uri.lastPathSegment.orEmpty()
            viewModelScope.launch(Dispatchers.IO) { useCases.recordRecentlyWatched(uri.toString()) }
            ready()?.let { setState(it.copy(uri = uri, title = currentTitle, positionMs = 0L)) }
        }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { _state.value = PlayerUiState.Error(error.message ?: text(R.string.player_error_playback)) }
    }
    init {
        viewModelScope.launch { useCases.observeSettings().collect { value ->
            settings = value; val s = ready() ?: return@collect
            setState(s.copy(settings = value, speed = if (value.rememberSpeed) value.speed else s.speed, mirror = if (value.mirrorEnabled) s.mirror else false, nightDim = if (value.nightLayerEnabled) s.nightDim else 0f))
            controller?.playbackParameters = PlaybackParameters((if (value.rememberSpeed) value.speed else s.speed).coerceIn(.25f, 4f))
            controller?.repeatMode = if (value.repeatEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            if (!value.autoHideControls) cancelAutoHide() else scheduleAutoHide()
        } }
        savedStateHandle.get<String>("player_uri")?.let { open(Uri.parse(it), savedStateHandle["player_title"] ?: "") }
    }
    fun dispatch(event: PlayerEvent) {
        when (event) {
            is PlayerEvent.Open -> open(event.uri, event.title)
            is PlayerEvent.SetQueue -> { queue = event.items; controller?.let { p -> val index = queue.indexOfFirst { it.uri.toString() == event.selectedUri }.coerceAtLeast(0); if (queue.isNotEmpty()) p.setMediaItems(queue.map(::mediaItemForVideo), index, p.currentPosition.coerceAtLeast(0L)) } }
            PlayerEvent.Retry -> currentUri?.let { open(it, currentTitle) }
            PlayerEvent.TogglePlay -> {
                val wasVisible = ready()?.controlsVisible ?: false
                controller?.let { player ->
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                        player.play()
                    } else if (player.isPlaying) {
                        player.pause()
                    } else {
                        player.play()
                    }
                    ready()?.let { setState(it.copy(playing = player.isPlaying)) }
                }
                if (wasVisible) showControls()
            }
            PlayerEvent.Previous -> controller?.let { player -> player.playWhenReady = true; player.seekToPreviousMediaItem() }
            PlayerEvent.Next -> controller?.let { player -> player.playWhenReady = true; player.seekToNextMediaItem() }
            PlayerEvent.ToggleControls -> { val s = ready() ?: return; setState(s.copy(controlsVisible = !s.controlsVisible)); if (s.controlsVisible) cancelAutoHide() else showControls() }
            PlayerEvent.HideControls -> { ready()?.let { setState(it.copy(controlsVisible = false)) }; cancelAutoHide() }
            PlayerEvent.Lock -> { ready()?.let { setState(it.copy(locked = true, controlsVisible = false)) }; cancelAutoHide() }; PlayerEvent.Unlock -> ready()?.let { setState(it.copy(locked = false, controlsVisible = true)); showControls() }
            PlayerEvent.Back -> { saveResume(); controller?.pause() }
            is PlayerEvent.SeekTo -> {
                val wasVisible = ready()?.controlsVisible ?: false
                seek(event.positionMs, revealControls = wasVisible)
            }
            is PlayerEvent.SeekBy -> {
                controller?.let { player ->
                    val wasPlaying = player.isPlaying || player.playWhenReady
                    val duration = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                    val position = (player.currentPosition + event.amountMs).coerceIn(0L, duration)
                    player.seekTo(position)
                    if (wasPlaying) player.play()
                    _playbackPosition.value = position
                    if (ready()?.controlsVisible == true) showControls()
                }
            }
            is PlayerEvent.SetSpeed -> {
                val wasVisible = ready()?.controlsVisible ?: false
                setSpeed(event.speed, revealControls = wasVisible)
            }
            is PlayerEvent.SetAspect -> { val m = event.mode.takeIf { it in setOf("fit", "fill", "zoom") } ?: "fit"; ready()?.let { setState(it.copy(aspectMode = m)) }; showControls() }
            is PlayerEvent.SetSheet -> { ready()?.let { setState(it.copy(sheet = event.sheet, controlsVisible = true)) }; if (event.sheet == null) showControls() else cancelAutoHide() }
            is PlayerEvent.ToggleSetting -> updateSetting(event.name, event.value)
            is PlayerEvent.SetNight -> ready()?.let { setState(it.copy(nightDim = event.value.coerceIn(0f, .7f))) }; is PlayerEvent.SetMirror -> ready()?.let { setState(it.copy(mirror = event.value)) }
            is PlayerEvent.SetBrightness -> { val v = event.value.coerceIn(.05f, 1f); ready()?.let { setState(it.copy(brightness = v)) }; _effects.tryEmit(PlayerEffect.SetWindowBrightness(v)) }
            is PlayerEvent.SetVolume -> { val v = event.value.coerceIn(0f, 1f); controller?.volume = 1f; ready()?.let { setState(it.copy(volume = v, muted = false)) }; _effects.tryEmit(PlayerEffect.SetSystemVolume(v)) }
            is PlayerEvent.SetTimeout -> updateNumeric { it.copy(controlsTimeoutMs = event.valueMs) }; is PlayerEvent.SetDoubleTapInterval -> updateNumeric { it.copy(doubleTapSeekMs = event.valueMs) }; is PlayerEvent.SetLongPressSpeed -> updateNumeric { it.copy(longPressSpeedValue = event.value.coerceIn(2f, 3f)) }; is PlayerEvent.SetSeekStep -> updateNumeric { it.copy(seekStepMs = event.valueMs) }; is PlayerEvent.SetNightDimAmount -> updateNumeric { it.copy(nightDimAmount = event.value) }
            is PlayerEvent.SetSleepTimer -> setSleepTimer(event.valueMs)
            PlayerEvent.SleepTimerFinished -> {
                sleepTimerRunnable = null
                controller?.pause()
                ready()?.let { setState(it.copy(sleepTimerRemainingMs = null, sleepTimerEndElapsedMs = null)) }
                _effects.tryEmit(PlayerEffect.ExitPlayer)
            }
            is PlayerEvent.ReplaceMedia -> controller?.let { it.setMediaItem(event.mediaItem, it.currentPosition); it.prepare(); it.play() }; is PlayerEvent.Notify -> feedback(event.message)
            PlayerEvent.MarkLoop -> markLoop(); PlayerEvent.ClearLoop -> ready()?.let { setState(it.copy(loopA = null, loopB = null)) }; PlayerEvent.ToggleMute -> { val s = ready() ?: return; controller?.volume = if (s.muted) 1f else 0f; setState(s.copy(muted = !s.muted)); showControls() }
            PlayerEvent.ToggleRepeat -> { val e = !(ready()?.settings?.repeatEnabled ?: false); updateSetting("repeatEnabled", e) }; PlayerEvent.TogglePip -> _effects.tryEmit(PlayerEffect.RequestPip); PlayerEvent.ToggleBackground -> { backgroundPlaybackRequested = true; _effects.tryEmit(PlayerEffect.MoveToBackground) }; PlayerEvent.ToggleOrientation -> ready()?.let { val mode = (it.orientationMode + 1) % 3; _effects.tryEmit(PlayerEffect.SetOrientation(mode)); setState(it.copy(orientationMode = mode, orientationLocked = mode != 0)) }
            is PlayerEvent.SetEqualizerBand, PlayerEvent.CaptureFrame, PlayerEvent.Cast -> Unit; PlayerEvent.ResetSettings -> viewModelScope.launch(Dispatchers.IO) { useCases.resetSettings() }
        }
    }
    private fun open(uri: Uri, title: String) { if (uri.toString().isBlank()) { _state.value = PlayerUiState.Empty; return }; currentUri = uri; currentTitle = title; viewModelScope.launch(Dispatchers.IO) { useCases.recordRecentlyWatched(uri.toString()) }; savedStateHandle["player_uri"] = uri.toString(); savedStateHandle["player_title"] = title; val preservedSleepEnd = ready()?.sleepTimerEndElapsedMs?.takeIf { it > SystemClock.elapsedRealtime() }; val preservedSleepRemaining = preservedSleepEnd?.let { (it - SystemClock.elapsedRealtime()).coerceAtLeast(0L) }; cancelAutoHide(); _state.value = PlayerUiState.Loading; viewModelScope.launch { try { withContext(Dispatchers.IO) { val descriptor = getApplication<Application>().contentResolver.openFileDescriptor(uri, "r") ?: error(uri.toString()); descriptor.close() }; settings = useCases.loadSettings(); val playback = useCases.loadResume(uri.toString()).first(); _playbackPosition.value = if (settings.rememberPosition) playback.positionMs else 0L; controller?.release(); controller = ExoPlayer.Builder(getApplication()).build().also { p -> p.addListener(listener); val i = queue.indexOfFirst { it.uri == uri }.coerceAtLeast(0); if (queue.isNotEmpty()) p.setMediaItems(queue.map(::mediaItemForVideo), i, if (settings.rememberPosition) playback.positionMs else 0L) else p.setMediaItem(MediaItem.fromUri(uri), if (settings.rememberPosition) playback.positionMs else 0L); p.playWhenReady = true; p.prepare(); p.playbackParameters = PlaybackParameters(if (settings.rememberSpeed) playback.speed else 1f); p.repeatMode = if (settings.repeatEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }; val audio = getApplication<Application>().getSystemService(AudioManager::class.java); val maxVolume = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0; val initialVolume = if (audio != null && maxVolume > 0) audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume else 0.5f; _state.value = PlayerUiState.Ready(uri, title, true, playback.positionMs, speed = playback.speed, aspectMode = playback.aspectMode, brightness = playback.brightness, volume = initialVolume, sleepTimerRemainingMs = preservedSleepRemaining, sleepTimerEndElapsedMs = preservedSleepEnd, settings = settings); showControls(); startPositionUpdates() } catch (e: SecurityException) { _state.value = PlayerUiState.PermissionRequired(true) } catch (e: Exception) { _state.value = PlayerUiState.Error(e.message ?: text(R.string.player_error_playback)) } } }
    private fun syncFromPlayer(p: Player) { val s = ready() ?: return; _playbackPosition.value = p.currentPosition.coerceAtLeast(0L); setState(s.copy(playing = p.isPlaying, durationMs = p.duration.coerceAtLeast(0), speed = p.playbackParameters.speed)); if (p.isPlaying) scheduleAutoHide() }
    private fun seek(v: Long, revealControls: Boolean = true) { val p = controller ?: return; val pos = v.coerceIn(0L, p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE); p.seekTo(pos); _playbackPosition.value = pos; if (revealControls) showControls() }
    private fun setSpeed(v: Float, revealControls: Boolean = true) { val speed = v.coerceIn(.25f, 4f); controller?.playbackParameters = PlaybackParameters(speed); ready()?.let { setState(it.copy(speed = speed)) }; if (revealControls) showControls() }
    private fun markLoop() { val s = ready() ?: return; val position = _playbackPosition.value; if (s.loopA == null) setState(s.copy(loopA = position)) else if (s.loopB == null) setState(s.copy(loopB = position)) else setState(s.copy(loopA = null, loopB = null)); showControls() }
    fun setPlayerUiStyle(style: Int) {
        val normalized = style.coerceIn(0, 1)
        ready()?.let { setState(it.copy(settings = it.settings.copy(playerUiStyle = normalized))) }
        viewModelScope.launch(Dispatchers.IO) { playerPreferences.setPlayerUiStyle(normalized) }
    }
    fun markPlayerStyleChosen() {
        ready()?.let { setState(it.copy(settings = it.settings.copy(hasChosenPlayerStyle = true))) }
        viewModelScope.launch(Dispatchers.IO) { playerPreferences.markPlayerStyleChosen() }
    }
    private fun updateSetting(name: String, value: Boolean) { viewModelScope.launch(Dispatchers.IO) { val c = useCases.loadSettings(); useCases.updateSettings({ s -> when(name) { "autoHideControls" -> s.copy(autoHideControls=value); "doubleTapSeek" -> s.copy(doubleTapSeek=value); "pinchScreenshotGesture" -> s.copy(pinchScreenshotGesture=value); "edgeVolumeGesture" -> s.copy(edgeVolumeGesture=value); "edgeBrightnessGesture" -> s.copy(edgeBrightnessGesture=value); "longPressSpeed" -> s.copy(longPressSpeed=value); "backgroundPlaybackEnabled" -> s.copy(backgroundPlaybackEnabled=value); "repeatEnabled" -> s.copy(repeatEnabled=value); "hasSeenPlayerGuide" -> s.copy(hasSeenPlayerGuide=value); else -> s } }, c) } }
    private fun updateNumeric(change: (PlayerSettings) -> PlayerSettings) { viewModelScope.launch(Dispatchers.IO) { val c = useCases.loadSettings(); useCases.updateSettings(change, c) } }
    private fun setSleepTimer(valueMs: Long) {
        sleepTimerRunnable?.let(handler::removeCallbacks)
        if (valueMs <= 0L) {
            sleepTimerRunnable = null
            ready()?.let { setState(it.copy(sleepTimerRemainingMs = null, sleepTimerEndElapsedMs = null)) }
            return
        }
        val endElapsedMs = SystemClock.elapsedRealtime() + valueMs
        ready()?.let { setState(it.copy(sleepTimerRemainingMs = valueMs, sleepTimerEndElapsedMs = endElapsedMs)) }
        sleepTimerRunnable = Runnable { dispatch(PlayerEvent.SleepTimerFinished) }
        handler.postDelayed(sleepTimerRunnable!!, valueMs)
    }
    private fun saveResume(positionMs: Long? = null) { val uri=currentUri ?: return; val s=ready() ?: return; val position = positionMs ?: controller?.currentPosition?.coerceAtLeast(0L) ?: s.positionMs; viewModelScope.launch(Dispatchers.IO) { useCases.saveResume(uri.toString(), SavedPlayback(position, s.speed, s.aspectMode, s.brightness)) } }
    private fun ready() = _state.value as? PlayerUiState.Ready
    private fun mediaItemForVideo(v: Video)=MediaItem.Builder().setUri(v.uri).setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(v.name).build()).build()
    private fun setState(v: PlayerUiState.Ready) { _state.value=v }; private fun feedback(m:String) { _effects.tryEmit(PlayerEffect.Toast(m)); ready()?.let { setState(it.copy(message=m)) } }; private fun text(id:Int)=getApplication<Application>().getString(id)
    private fun showControls() { ready()?.let { if (!it.locked) setState(it.copy(controlsVisible=true)) }; scheduleAutoHide() }; private fun scheduleAutoHide() { cancelAutoHide(); val s=ready() ?: return; if (!settings.autoHideControls || !s.playing || s.sheet != null || s.locked) return; controlsRunnable=Runnable { ready()?.let { if (it.playing && it.sheet==null && !it.locked) setState(it.copy(controlsVisible=false)) } }; handler.postDelayed(controlsRunnable!!, settings.controlsTimeoutMs.toLong()) }; private fun cancelAutoHide() { controlsRunnable?.let(handler::removeCallbacks); controlsRunnable=null }
    private fun startPositionUpdates() { positionRunnable?.let(handler::removeCallbacks); positionRunnable=object:Runnable { override fun run(){ controller?.let(::syncFromPlayer); if (!isCleared) handler.postDelayed(this,250) } }; handler.post(positionRunnable!!) }
    private val isCleared get() = viewModelScope.coroutineContext[kotlinx.coroutines.Job]?.isActive != true
    fun mediaPlayer(): Player? = controller
    fun feedbackForUi(message: String) = feedback(message)
    fun equalizerBands(): List<PlayerPlaybackService.AudioBand> = PlayerPlaybackService.readEqualizerBands()
    fun stopForLifecycle() { if (!backgroundPlaybackRequested) { saveResume(); controller?.pause() } }
    fun resumeFromLifecycle() { if (controller == null) currentUri?.let { open(it, currentTitle) } }
    override fun onCleared() { cancelAutoHide(); positionRunnable?.let(handler::removeCallbacks); sleepTimerRunnable?.let(handler::removeCallbacks); saveResume(); controller?.release(); controller=null; super.onCleared() }
}

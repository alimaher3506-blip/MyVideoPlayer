package com.alimaher.myvideoplayer.player.service

import android.media.audiofx.Equalizer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@UnstableApi
class PlayerPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var equalizer: Equalizer? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
        }
        exoPlayer = player
        instance = this
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    private fun setEqualizerEnabled(enabled: Boolean): Boolean = runCatching {
        val player = exoPlayer ?: return false
        if (enabled) {
            if (equalizer == null) {
                val sessionId = player.audioSessionId
                if (sessionId == 0) return false
                equalizer = Equalizer(0, sessionId)
            }
            equalizer?.enabled = true
        } else {
            equalizer?.enabled = false
        }
        true
    }.getOrDefault(false)

    private fun bands(): List<AudioBand> = runCatching {
        val eq = equalizer ?: return emptyList()
        (0 until eq.numberOfBands.toInt()).map { index ->
            AudioBand(index.toShort(), eq.getCenterFreq(index.toShort()) / 1_000, eq.getBandLevel(index.toShort()), eq.bandLevelRange[0], eq.bandLevelRange[1])
        }
    }.getOrDefault(emptyList())

    private fun setBandLevel(band: Short, level: Short): Boolean = runCatching {
        val eq = equalizer ?: return false
        val range = eq.bandLevelRange
        eq.setBandLevel(band, level.coerceIn(range[0], range[1]))
        true
    }.getOrDefault(false)

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val player = exoPlayer
        if (player?.isPlaying != true) stopSelf()
    }

    override fun onDestroy() {
        runCatching { equalizer?.release() }
        equalizer = null
        runCatching { mediaSession?.release() }
        mediaSession = null
        runCatching { exoPlayer?.release() }
        exoPlayer = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    data class AudioBand(val index: Short, val centerKhz: Int, val level: Short, val min: Short, val max: Short)

    companion object {
        @Volatile private var instance: PlayerPlaybackService? = null
        fun configureEqualizer(enabled: Boolean): Boolean = instance?.setEqualizerEnabled(enabled) ?: false
        fun readEqualizerBands(): List<AudioBand> = instance?.bands().orEmpty()
        fun changeEqualizerBand(index: Short, level: Short): Boolean = instance?.setBandLevel(index, level) ?: false
    }
}

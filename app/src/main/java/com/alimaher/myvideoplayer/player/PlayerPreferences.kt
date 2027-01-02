package com.alimaher.myvideoplayer.player

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.playerDataStore by preferencesDataStore(name = "player_settings")

data class PlayerSettings(
    val autoHideControls: Boolean = true,
    val controlsTimeoutMs: Int = 3_500,
    val doubleTapSeek: Boolean = true,
    val doubleTapSeekMs: Int = 10_000,
    val pinchScreenshotGesture: Boolean = true,
    val edgeVolumeGesture: Boolean = true,
    val edgeBrightnessGesture: Boolean = true,
    val longPressSpeed: Boolean = true,
    val longPressSpeedValue: Float = 2f,
    val rememberPosition: Boolean = true,
    val rememberBrightness: Boolean = false,
    val rememberSpeed: Boolean = true,
    val rememberAspect: Boolean = true,
    val speed: Float = 1f,
    val mirrorEnabled: Boolean = true,
    val orientationLockEnabled: Boolean = true,
    val backgroundPlaybackEnabled: Boolean = true,
    val pipEnabled: Boolean = true,
    val abLoopEnabled: Boolean = true,
    val nightLayerEnabled: Boolean = true,
    val nightDimAmount: Float = 0.28f,
    val screenshotEnabled: Boolean = true,
    val audioEffectsEnabled: Boolean = true,
    val repeatEnabled: Boolean = false,
    val seekStepMs: Int = 10_000,
    val aspectMode: String = "fit",
    val showLiveClock: Boolean = true,
    val showRemainingTime: Boolean = true,
    val toolbarAlignRight: Boolean = true,
    val toolbarOrder: String = "speed,sleep,screenshot,background,mute,orientation",
    val glassToolbarAlignRight: Boolean = true,
    val glassToolbarOrder: String = "speed,sleep,screenshot,background,mute,orientation",
    val glassOverflowArrowTools: String = "",
    val smartGroupingEnabled: Boolean = false,
    val hasSeenPlayerGuide: Boolean = false,
    val playerUiStyle: Int = 1,
    val hasChosenPlayerStyle: Boolean = false
)

data class SavedPlayback(val positionMs: Long = 0L, val speed: Float = 1f, val aspectMode: String = "fit", val brightness: Float = 0.5f)

class PlayerPreferencesRepository(private val context: Context) {
    private object K {
        val autoHide = booleanPreferencesKey("auto_hide_controls")
        val timeout = intPreferencesKey("controls_timeout_ms")
        val doubleTap = booleanPreferencesKey("double_tap_seek")
        val doubleTapMs = intPreferencesKey("double_tap_seek_ms")
        val pinchScreenshot = booleanPreferencesKey("pinch_screenshot_gesture")
        val volumeGesture = booleanPreferencesKey("edge_volume_gesture")
        val brightnessGesture = booleanPreferencesKey("edge_brightness_gesture")
        val longPress = booleanPreferencesKey("long_press_speed")
        val longPressSpeed = floatPreferencesKey("long_press_speed_value")
        val rememberPosition = booleanPreferencesKey("remember_position")
        val rememberBrightness = booleanPreferencesKey("remember_brightness")
        val rememberSpeed = booleanPreferencesKey("remember_speed")
        val rememberAspect = booleanPreferencesKey("remember_aspect")
        val speed = floatPreferencesKey("speed")
        val mirror = booleanPreferencesKey("mirror_enabled")
        val orientation = booleanPreferencesKey("orientation_lock_enabled")
        val background = booleanPreferencesKey("background_playback_enabled")
        val pip = booleanPreferencesKey("pip_enabled")
        val abLoop = booleanPreferencesKey("ab_loop_enabled")
        val night = booleanPreferencesKey("night_layer_enabled")
        val nightAmount = floatPreferencesKey("night_dim_amount")
        val screenshot = booleanPreferencesKey("screenshot_enabled")
        val audio = booleanPreferencesKey("audio_effects_enabled")
        val repeat = booleanPreferencesKey("repeat_enabled")
        val seekStep = intPreferencesKey("seek_step_ms")
        val aspect = stringPreferencesKey("aspect_mode")
        val showLiveClock = booleanPreferencesKey("show_live_clock")
        val showRemainingTime = booleanPreferencesKey("show_remaining_time")
        val toolbarAlignRight = booleanPreferencesKey("toolbar_align_right")
        val toolbarOrderKey = stringPreferencesKey("toolbar_order")
        val glassToolbarAlignRight = booleanPreferencesKey("glass_toolbar_alignment")
        val glassToolbarOrder = stringPreferencesKey("glass_toolbar_order")
        val glassOverflowArrowTools = stringPreferencesKey("glass_overflow_arrow_tools")
        val smartGrouping = booleanPreferencesKey("smart_grouping_enabled")
        val hasSeenPlayerGuide = booleanPreferencesKey("has_seen_player_guide")
        val playerUiStyle = intPreferencesKey("player_ui_style")
        val hasChosenPlayerStyle = booleanPreferencesKey("has_chosen_player_style")
    }

    private val defaults = PlayerSettings()
    private val homePrefsKey = stringPreferencesKey("home_prefs")
    private val recentlyWatchedKey = stringPreferencesKey("recently_watched")
    private val themeKey = intPreferencesKey("app_theme")
    private val safePreferences = context.playerDataStore.data.catch { error ->
        if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw error
    }
    val homePreferences: Flow<String> = safePreferences.map { it[homePrefsKey] ?: "" }
    val recentlyWatched: Flow<List<String>> = safePreferences.map { prefs ->
        prefs[recentlyWatchedKey].orEmpty().split('\n').filter(String::isNotBlank)
    }
    val theme: Flow<Int> = safePreferences.map { (it[themeKey] ?: 1).coerceIn(0, 10) }
    val playerUiStyle: Flow<Int> = safePreferences.map { (it[K.playerUiStyle] ?: defaults.playerUiStyle).coerceIn(0, 1) }
    val hasChosenPlayerStyle: Flow<Boolean> = safePreferences.map { it[K.hasChosenPlayerStyle] ?: defaults.hasChosenPlayerStyle }
    suspend fun saveHomePreferences(value: String) { context.playerDataStore.edit { it[homePrefsKey] = value } }
    suspend fun recordRecentlyWatched(uri: String) {
        context.playerDataStore.edit { prefs ->
            val existing = prefs[recentlyWatchedKey].orEmpty().split('\n').filter(String::isNotBlank)
            prefs[recentlyWatchedKey] = (listOf(uri) + existing.filterNot { it == uri }).take(500).joinToString("\n")
        }
    }
    suspend fun clearRecentlyWatched() { context.playerDataStore.edit { it.remove(recentlyWatchedKey) } }
    suspend fun saveTheme(value: Int) { context.playerDataStore.edit { it[themeKey] = value.coerceIn(0, 10) } }
    suspend fun setPlayerUiStyle(style: Int) { context.playerDataStore.edit { it[K.playerUiStyle] = style.coerceIn(0, 1) } }
    suspend fun markPlayerStyleChosen() { context.playerDataStore.edit { it[K.hasChosenPlayerStyle] = true } }

    val settings: Flow<PlayerSettings> = safePreferences.map { p ->
        PlayerSettings(
            autoHideControls = p[K.autoHide] ?: defaults.autoHideControls,
            controlsTimeoutMs = (p[K.timeout] ?: defaults.controlsTimeoutMs).coerceIn(1_000, 15_000),
            doubleTapSeek = p[K.doubleTap] ?: defaults.doubleTapSeek,
            doubleTapSeekMs = (p[K.doubleTapMs] ?: defaults.doubleTapSeekMs).coerceIn(1_000, 60_000),
            pinchScreenshotGesture = p[K.pinchScreenshot] ?: defaults.pinchScreenshotGesture,
            edgeVolumeGesture = p[K.volumeGesture] ?: defaults.edgeVolumeGesture,
            edgeBrightnessGesture = p[K.brightnessGesture] ?: defaults.edgeBrightnessGesture,
            longPressSpeed = p[K.longPress] ?: defaults.longPressSpeed,
            longPressSpeedValue = (p[K.longPressSpeed] ?: defaults.longPressSpeedValue).coerceIn(2f, 3f),
            rememberPosition = p[K.rememberPosition] ?: defaults.rememberPosition,
            rememberBrightness = p[K.rememberBrightness] ?: defaults.rememberBrightness,
            rememberSpeed = p[K.rememberSpeed] ?: defaults.rememberSpeed,
            rememberAspect = p[K.rememberAspect] ?: defaults.rememberAspect,
            speed = (p[K.speed] ?: defaults.speed).coerceIn(0.25f, 4f),
            mirrorEnabled = p[K.mirror] ?: defaults.mirrorEnabled,
            orientationLockEnabled = p[K.orientation] ?: defaults.orientationLockEnabled,
            backgroundPlaybackEnabled = p[K.background] ?: defaults.backgroundPlaybackEnabled,
            pipEnabled = p[K.pip] ?: defaults.pipEnabled,
            abLoopEnabled = p[K.abLoop] ?: defaults.abLoopEnabled,
            nightLayerEnabled = p[K.night] ?: defaults.nightLayerEnabled,
            nightDimAmount = (p[K.nightAmount] ?: defaults.nightDimAmount).coerceIn(.1f, .7f),
            screenshotEnabled = p[K.screenshot] ?: defaults.screenshotEnabled,
            audioEffectsEnabled = p[K.audio] ?: defaults.audioEffectsEnabled,
            repeatEnabled = p[K.repeat] ?: defaults.repeatEnabled,
            seekStepMs = (p[K.seekStep] ?: defaults.seekStepMs).coerceIn(1_000, 60_000),
            aspectMode = p[K.aspect]?.takeIf { it in setOf("fit", "fill", "zoom") } ?: defaults.aspectMode,
            showLiveClock = p[K.showLiveClock] ?: defaults.showLiveClock,
            showRemainingTime = p[K.showRemainingTime] ?: defaults.showRemainingTime,
            toolbarAlignRight = p[K.toolbarAlignRight] ?: defaults.toolbarAlignRight,
            toolbarOrder = p[K.toolbarOrderKey]?.takeIf { it.isNotBlank() } ?: defaults.toolbarOrder,
            glassToolbarAlignRight = p[K.glassToolbarAlignRight] ?: defaults.glassToolbarAlignRight,
            glassToolbarOrder = p[K.glassToolbarOrder]?.takeIf { it.isNotBlank() } ?: defaults.glassToolbarOrder,
            glassOverflowArrowTools = p[K.glassOverflowArrowTools].orEmpty(),
            smartGroupingEnabled = p[K.smartGrouping] ?: defaults.smartGroupingEnabled,
            hasSeenPlayerGuide = p[K.hasSeenPlayerGuide] ?: defaults.hasSeenPlayerGuide,
            playerUiStyle = (p[K.playerUiStyle] ?: defaults.playerUiStyle).coerceIn(0, 1),
            hasChosenPlayerStyle = p[K.hasChosenPlayerStyle] ?: defaults.hasChosenPlayerStyle
        )
    }

    suspend fun update(transform: (PlayerSettings) -> PlayerSettings, current: PlayerSettings) {
        val value = transform(current)
        context.playerDataStore.edit { p ->
            p[K.autoHide] = value.autoHideControls
            p[K.timeout] = value.controlsTimeoutMs.coerceIn(1_000, 15_000)
            p[K.doubleTap] = value.doubleTapSeek
            p[K.doubleTapMs] = value.doubleTapSeekMs.coerceIn(1_000, 60_000)
            p[K.pinchScreenshot] = value.pinchScreenshotGesture
            p[K.volumeGesture] = value.edgeVolumeGesture
            p[K.brightnessGesture] = value.edgeBrightnessGesture
            p[K.longPress] = value.longPressSpeed
            p[K.longPressSpeed] = value.longPressSpeedValue.coerceIn(2f, 3f)
            p[K.rememberPosition] = value.rememberPosition
            p[K.rememberBrightness] = value.rememberBrightness
            p[K.rememberSpeed] = value.rememberSpeed
            p[K.rememberAspect] = value.rememberAspect
            p[K.speed] = value.speed.coerceIn(0.25f, 4f)
            p[K.mirror] = value.mirrorEnabled
            p[K.orientation] = value.orientationLockEnabled
            p[K.background] = value.backgroundPlaybackEnabled
            p[K.pip] = value.pipEnabled
            p[K.abLoop] = value.abLoopEnabled
            p[K.night] = value.nightLayerEnabled
            p[K.nightAmount] = value.nightDimAmount.coerceIn(.1f, .7f)
            p[K.screenshot] = value.screenshotEnabled
            p[K.audio] = value.audioEffectsEnabled
            p[K.repeat] = value.repeatEnabled
            p[K.seekStep] = value.seekStepMs.coerceIn(1_000, 60_000)
            p[K.aspect] = value.aspectMode.takeIf { it in setOf("fit", "fill", "zoom") } ?: "fit"
            p[K.showLiveClock] = value.showLiveClock
            p[K.showRemainingTime] = value.showRemainingTime
            p[K.toolbarAlignRight] = value.toolbarAlignRight
            p[K.toolbarOrderKey] = value.toolbarOrder
            p[K.glassToolbarAlignRight] = value.glassToolbarAlignRight
            p[K.glassToolbarOrder] = value.glassToolbarOrder
            p[K.glassOverflowArrowTools] = value.glassOverflowArrowTools
            p[K.smartGrouping] = value.smartGroupingEnabled
            p[K.hasSeenPlayerGuide] = value.hasSeenPlayerGuide
            p[K.playerUiStyle] = value.playerUiStyle.coerceIn(0, 1)
            p[K.hasChosenPlayerStyle] = value.hasChosenPlayerStyle
        }
    }

    fun savedPlayback(uri: String): Flow<SavedPlayback> = safePreferences.map { p ->
        val id = Base64.encodeToString(uri.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        SavedPlayback(
            positionMs = p[longPreferencesKey("resume_$id")]?.coerceAtLeast(0L) ?: 0L,
            speed = (p[floatPreferencesKey("resume_speed_$id")] ?: 1f).coerceIn(0.25f, 4f),
            aspectMode = p[stringPreferencesKey("resume_aspect_$id")]?.takeIf { it in setOf("fit", "fill", "zoom") } ?: "fit",
            brightness = (p[floatPreferencesKey("resume_brightness_$id")] ?: 0.5f).coerceIn(.05f, 1f)
        )
    }

    val allResumePositions: Flow<Map<String, Long>> = safePreferences.map { prefs ->
        val result = mutableMapOf<String, Long>()
        for ((key, value) in prefs.asMap()) {
            val name = key.name
            if (name.startsWith("resume_") &&
                !name.startsWith("resume_speed_") &&
                !name.startsWith("resume_aspect_") &&
                !name.startsWith("resume_brightness_") &&
                value is Long
            ) {
                val id = name.removePrefix("resume_")
                runCatching {
                    val uriBytes = Base64.decode(id, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                    result[String(uriBytes)] = value
                }
            }
        }
        result
    }

    suspend fun savePlayback(uri: String, value: SavedPlayback) {
        val id = Base64.encodeToString(uri.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        context.playerDataStore.edit { p ->
            p[longPreferencesKey("resume_$id")] = value.positionMs.coerceAtLeast(0L)
            p[floatPreferencesKey("resume_speed_$id")] = value.speed.coerceIn(0.25f, 4f)
            p[stringPreferencesKey("resume_aspect_$id")] = value.aspectMode.takeIf { it in setOf("fit", "fill", "zoom") } ?: "fit"
            p[floatPreferencesKey("resume_brightness_$id")] = value.brightness.coerceIn(.05f, 1f)
        }
    }

    suspend fun reset() {
        update({ PlayerSettings() }, PlayerSettings())
    }
}

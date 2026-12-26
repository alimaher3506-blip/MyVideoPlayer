package com.alimaher.myvideoplayer.player

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class PlayerUseCases(context: Context) {
    private val repository = PlayerPreferencesRepository(context.applicationContext)

    fun observeSettings(): Flow<PlayerSettings> = repository.settings
    fun observeHomePreferences(): Flow<String> = repository.homePreferences
    fun observeRecentlyWatched(): Flow<List<String>> = repository.recentlyWatched
    fun observeTheme(): Flow<Int> = repository.theme
    suspend fun saveHomePreferences(value: String) = repository.saveHomePreferences(value)
    suspend fun recordRecentlyWatched(uri: String) = repository.recordRecentlyWatched(uri)
    suspend fun clearRecentlyWatched() = repository.clearRecentlyWatched()
    suspend fun saveTheme(value: Int) = repository.saveTheme(value)

    suspend fun loadSettings(): PlayerSettings = repository.settings.first()

    fun loadResume(uri: String): Flow<SavedPlayback> = repository.savedPlayback(uri)
    fun observeAllResumePositions(): Flow<Map<String, Long>> = repository.allResumePositions

    suspend fun updateSettings(change: (PlayerSettings) -> PlayerSettings, current: PlayerSettings) =
        repository.update(change, current)

    suspend fun saveResume(uri: String, playback: SavedPlayback) = repository.savePlayback(uri, playback)

    suspend fun resetSettings() = repository.reset()
}

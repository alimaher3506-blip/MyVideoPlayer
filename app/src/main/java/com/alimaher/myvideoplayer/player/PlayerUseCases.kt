package com.alimaher.myvideoplayer.player

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class PlayerUseCases(context: Context) {
    private val repository = PlayerPreferencesRepository(context.applicationContext)

    fun observeSettings(): Flow<PlayerSettings> = repository.settings

    suspend fun loadSettings(): PlayerSettings = repository.settings.first()

    fun loadResume(uri: String): Flow<SavedPlayback> = repository.savedPlayback(uri)

    suspend fun updateSettings(change: (PlayerSettings) -> PlayerSettings, current: PlayerSettings) =
        repository.update(change, current)

    suspend fun saveResume(uri: String, playback: SavedPlayback) = repository.savePlayback(uri, playback)

    suspend fun resetSettings() = repository.reset()
}

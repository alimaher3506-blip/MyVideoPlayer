package com.alimaher.myvideoplayer

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.provider.MediaStore
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object VideoThumbnailCache {
    private const val TAG = "VideoThumbnailCache"
    private val cache = object : LruCache<Long, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt()
    ) {
        override fun sizeOf(key: Long, value: ImageBitmap): Int = value.width * value.height * 4 / 1024
    }
    private val loadSemaphore = Semaphore(permits = 2)

    fun get(videoId: Long): ImageBitmap? = cache.get(videoId)

    suspend fun load(context: Context, videoId: Long, uri: android.net.Uri): ImageBitmap? =
        loadSemaphore.withPermit {
            cache.get(videoId) ?: try {
                withContext(Dispatchers.IO) {
                    loadBitmap(context.applicationContext, videoId, uri)?.asImageBitmap()
                }?.also { cache.put(videoId, it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Unable to load thumbnail for video $videoId", error)
                null
            }
        }

    @Suppress("DEPRECATION")
    private fun loadBitmap(context: Context, videoId: Long, uri: android.net.Uri): Bitmap? {
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(uri, Size(320, 180), null)
        } else {
            MediaStore.Video.Thumbnails.getThumbnail(
                context.contentResolver,
                videoId,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null
            )
        }
        bitmap?.prepareToDraw()
        return bitmap
    }
}

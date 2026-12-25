package com.alimaher.myvideoplayer

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.provider.MediaStore
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object VideoThumbnailCache {
    private const val TAG = "VideoThumbnailCache"
    private val cache = object : LruCache<Long, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: ImageBitmap): Int = value.width * value.height * 4
    }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun get(videoId: Long): ImageBitmap? = cache.get(videoId)

    fun load(context: Context, videoId: Long, uri: android.net.Uri, onLoaded: (ImageBitmap?) -> Unit): Job {
        val appContext = context.applicationContext
        return ioScope.launch {
            try {
                val image = cache.get(videoId) ?: loadBitmap(appContext, videoId, uri)?.asImageBitmap()?.also {
                    cache.put(videoId, it)
                }
                if (!Thread.currentThread().isInterrupted) mainHandler.post { onLoaded(image) }
            } catch (error: Exception) {
                if (!Thread.currentThread().isInterrupted) {
                    Log.w(TAG, "Unable to load thumbnail for video $videoId", error)
                    mainHandler.post { onLoaded(null) }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun loadBitmap(context: Context, videoId: Long, uri: android.net.Uri): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(uri, Size(320, 180), null)
        } else {
            MediaStore.Video.Thumbnails.getThumbnail(
                context.contentResolver,
                videoId,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null
            )
        }
}

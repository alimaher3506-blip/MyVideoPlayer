package com.alimaher.myvideoplayer

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

object VideoThumbnailCache {
    private const val TAG = "VideoThumbnailCache"
    private const val THUMBNAIL_WIDTH = 512
    private const val THUMBNAIL_HEIGHT = 320
    private val targetSize = Size(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT)
    private val cache = object : LruCache<Long, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt()
    ) {
        override fun sizeOf(key: Long, value: ImageBitmap): Int = value.width * value.height * 4 / 1024
    }
    private val loadSemaphore = Semaphore(permits = 2)

    fun get(videoId: Long): ImageBitmap? = cache.get(videoId)

    suspend fun load(context: Context, videoId: Long, uri: Uri): ImageBitmap? =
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
    private fun loadBitmap(context: Context, videoId: Long, uri: Uri): Bitmap? {
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            thumbnailUtilsBitmap(context, uri) ?: retrieverBitmap(context, uri)
        } else {
            retrieverBitmap(context, uri) ?: MediaStore.Video.Thumbnails.getThumbnail(
                context.contentResolver,
                videoId,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null
            )
        }
        bitmap?.prepareToDraw()
        return bitmap
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun thumbnailUtilsBitmap(context: Context, uri: Uri): Bitmap? {
        val path = mediaFilePath(context, uri) ?: return null
        return try {
            ThumbnailUtils.createVideoThumbnail(File(path), targetSize, null)
        } catch (error: Exception) {
            Log.w(TAG, "Unable to build HD thumbnail for $uri", error)
            null
        }
    }

    private fun retrieverBitmap(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    THUMBNAIL_WIDTH,
                    THUMBNAIL_HEIGHT
                )
            } else {
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Unable to decode thumbnail frame for $uri", error)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun mediaFilePath(context: Context, uri: Uri): String? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return uri.path
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        return try {
            context.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.DATA), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)) else null
            }?.takeIf { it.isNotBlank() }
        } catch (error: Exception) {
            Log.w(TAG, "Unable to resolve a file path for $uri", error)
            null
        }
    }
}

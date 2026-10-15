package com.combs.layercut.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.combs.layercut.AppLog
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Loads small preview pictures for the timeline and the project list. Results are cached in memory.
 * Decoding is limited to a few at a time so a long timeline cannot exhaust memory.
 */
object Thumbnails {
    private const val CACHE_BYTES = 24 * 1024 * 1024
    private const val MAX_PARALLEL = 2
    private const val US_PER_MS = 1_000L
    private const val STRAIGHT_ANGLE = 180

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val gate = Semaphore(MAX_PARALLEL)

    /** Returns a picture no larger than [sizePx] on its longer side, or null if the media cannot be read. */
    suspend fun load(context: Context, uri: String, isVideo: Boolean, atMs: Long, sizePx: Int): Bitmap? {
        val key = "$uri|$atMs|$sizePx"
        cache.get(key)?.let { return it }
        val bitmap = gate.withPermit {
            withContext(Dispatchers.IO) {
                try {
                    if (isVideo) videoFrame(context, uri, atMs, sizePx) else image(context, uri, sizePx)
                } catch (e: IOException) {
                    AppLog.error("thumbnail_failed", e)
                    null
                } catch (e: IllegalArgumentException) {
                    AppLog.error("thumbnail_failed", e)
                    null
                } catch (e: RuntimeException) {
                    // MediaMetadataRetriever reports unreadable media as a plain RuntimeException.
                    AppLog.error("thumbnail_failed", e)
                    null
                }
            }
        }
        if (bitmap != null) cache.put(key, bitmap)
        return bitmap
    }

    private fun videoFrame(context: Context, uri: String, atMs: Long, sizePx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uri))
            val timeUs = atMs * US_PER_MS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val (width, height) = displaySize(retriever)
                if (width > 0 && height > 0) {
                    val ratio = minOf(1f, sizePx.toFloat() / maxOf(width, height))
                    val target = (width * ratio).toInt().coerceAtLeast(1) to (height * ratio).toInt().coerceAtLeast(1)
                    return retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, target.first, target.second)
                }
            }
            val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            return scaleDown(frame, sizePx)
        } finally {
            retriever.release()
        }
    }

    /** Width and height as the viewer sees them, after the rotation stored in the file. */
    private fun displaySize(retriever: MediaMetadataRetriever): Pair<Int, Int> {
        fun meta(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
        val width = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val height = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val quarterTurned = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % STRAIGHT_ANGLE != 0
        return if (quarterTurned) height to width else width to height
    }

    private fun image(context: Context, uri: String, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = context.contentResolver.openInputStream(Uri.parse(uri))?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        return scaleDown(decoded, sizePx)
    }

    private fun scaleDown(source: Bitmap, sizePx: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= sizePx) return source
        val ratio = sizePx.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(source, (source.width * ratio).toInt().coerceAtLeast(1), (source.height * ratio).toInt().coerceAtLeast(1), true)
        if (scaled !== source) source.recycle()
        return scaled
    }
}

/** A thumbnail as Compose state. It is null until loaded, and stays null if the media cannot be read. */
@Composable
fun rememberThumbnail(uri: String, isVideo: Boolean, atMs: Long, sizePx: Int): State<ImageBitmap?> {
    val context = LocalContext.current.applicationContext
    return produceState<ImageBitmap?>(initialValue = null, uri, isVideo, atMs, sizePx) {
        value = if (uri.isEmpty()) null else Thumbnails.load(context, uri, isVideo, atMs, sizePx)?.asImageBitmap()
    }
}

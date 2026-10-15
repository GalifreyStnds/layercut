package com.combs.layercut

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Facts about a picked file. Sizes are as displayed, after rotation metadata. Zero means unknown. */
data class MediaInfo(val durationMs: Long?, val widthPx: Int, val heightPx: Int)

/** Reads facts about picked media. Runs off the main thread and never hangs on a bad file. */
object MediaProbe {
    private const val PROBE_TIMEOUT_MS = 10_000L
    private const val ROTATION_QUARTER = 90
    private const val PNG_QUALITY = 100

    /** Playable length of a video or audio file in milliseconds, or null if it cannot be read. */
    suspend fun durationMs(context: Context, uri: Uri): Long? = video(context, uri)?.durationMs

    /** Length and display size of a video or audio file. Null when unreadable or empty. */
    suspend fun video(context: Context, uri: Uri): MediaInfo? =
        withTimeoutOrNull(PROBE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) { readVideo(context, uri) }
        }

    /** Display size of an image after EXIF orientation. Null when unreadable. */
    suspend fun image(context: Context, uri: Uri): MediaInfo? =
        withTimeoutOrNull(PROBE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) { readImage(context, uri) }
        }

    /** Saves the video frame nearest [timeUs] as a PNG. Returns false when the frame cannot be read. */
    suspend fun saveFrame(context: Context, uri: Uri, timeUs: Long, target: java.io.File): Boolean =
        withTimeoutOrNull(PROBE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) { writeFrame(context, uri, timeUs, target) }
        } ?: false

    private fun writeFrame(context: Context, uri: Uri, timeUs: Long, target: java.io.File): Boolean {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: return false
            try {
                java.io.FileOutputStream(target).use { frame.compress(android.graphics.Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
            } finally {
                frame.recycle()
            }
        } catch (e: IOException) {
            AppLog.warn("frame_save_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            false
        } catch (e: RuntimeException) {
            AppLog.warn("frame_save_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            false
        } finally {
            retriever.release()
        }
    }

    private fun readVideo(context: Context, uri: Uri): MediaInfo? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            fun key(k: Int) = retriever.extractMetadata(k)?.toIntOrNull() ?: 0
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0 } ?: return null
            val width = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val turned = (key(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) / ROTATION_QUARTER) % 2 == 1
            if (turned) MediaInfo(duration, height, width) else MediaInfo(duration, width, height)
        } catch (e: RuntimeException) {
            // Corrupt or unsupported media. The caller reports a generic import failure.
            AppLog.warn("probe_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            null
        } finally {
            retriever.release()
        }
    }

    private fun readImage(context: Context, uri: Uri): MediaInfo? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val orientation = context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val swapped = orientation in SWAPPING_ORIENTATIONS
            if (swapped) MediaInfo(null, bounds.outHeight, bounds.outWidth) else MediaInfo(null, bounds.outWidth, bounds.outHeight)
        } catch (e: IOException) {
            AppLog.warn("probe_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            null
        } catch (e: RuntimeException) {
            AppLog.warn("probe_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            null
        }
    }

    private val SWAPPING_ORIENTATIONS = setOf(
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE,
    )
}

package com.combs.layercut

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Reads facts about picked media. Runs off the main thread and never hangs on a bad file. */
object MediaProbe {
    private const val PROBE_TIMEOUT_MS = 10_000L

    /** Playable length of a video or audio file in milliseconds, or null if it cannot be read. */
    suspend fun durationMs(context: Context, uri: Uri): Long? =
        withTimeoutOrNull(PROBE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) { readDuration(context, uri) }
        }

    private fun readDuration(context: Context, uri: Uri): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0 }
        } catch (e: RuntimeException) {
            // Corrupt or unsupported media. The caller reports a generic import failure.
            AppLog.warn("probe_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            null
        } finally {
            retriever.release()
        }
    }
}

package com.combs.layercut

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Makes the small preview copy of a video. The copy is short-side [ProxyStore.PROXY_SHORT_SIDE], 30 fps,
 * with a keyframe every half second so scrubbing lands on a picture almost at once.
 * Call [generate] from any coroutine. Cancelling the coroutine stops the work and removes the partial file.
 */
@UnstableApi
class ProxyGenerator(private val context: Context, private val store: ProxyStore) {
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Returns true when the proxy for [sourceUri] now exists. Failure is recorded so it is not retried. */
    suspend fun generate(sourceUri: String): Boolean {
        val target = store.fileFor(sourceUri)
        if (target.isFile && target.length() > 0) return true
        val partial = File(target.parentFile, "${target.name}.part")
        partial.parentFile?.mkdirs()
        partial.delete()
        var finished = false
        try {
            finished = transcode(Uri.parse(sourceUri), partial)
        } finally {
            // A cancelled or failed render never leaves a half-written file where the preview would find it.
            if (!(finished && partial.renameTo(target))) partial.delete()
        }
        if (!finished) store.markFailed(sourceUri)
        return finished && target.isFile
    }

    private suspend fun transcode(source: Uri, target: File): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val item = EditedMediaItem.Builder(MediaItem.fromUri(source))
                .setEffects(
                    Effects(
                        emptyList(),
                        listOf(
                            Presentation.createForShortSide(ProxyStore.PROXY_SHORT_SIDE),
                            FrameDropEffect.createDefaultFrameDropEffect(PROXY_FPS),
                        ),
                    ),
                )
                .build()
            val encoder = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(PROXY_BITRATE)
                        .setiFrameIntervalSeconds(KEYFRAME_SECONDS)
                        .build(),
                )
                .build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoder)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        AppLog.warn("proxy_failed", fields = arrayOf("code" to exportException.errorCodeName))
                        if (continuation.isActive) continuation.resume(false)
                    }
                })
                .build()
            continuation.invokeOnCancellation { mainHandler.post { transformer.cancel() } }
            transformer.start(item, target.absolutePath)
        }
    }

    private companion object {
        const val PROXY_FPS = 30f
        const val PROXY_BITRATE = 2_500_000
        const val KEYFRAME_SECONDS = 0.5f
    }
}

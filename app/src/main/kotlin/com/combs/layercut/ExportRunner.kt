package com.combs.layercut

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.combs.layercut.core.Project
import com.combs.layercut.core.VideoCodec
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Raised when an export cannot finish. The message is generic and safe to show. */
class ExportFailedException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Renders a project to an MP4 and saves it to the phone's gallery under Movies/LayerCut.
 * Call [export] from the main thread. Cancelling the calling coroutine cancels the render.
 */
@UnstableApi
class ExportRunner(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Returns the gallery Uri of the finished video. @throws ExportFailedException on any failure. */
    suspend fun export(project: Project, onProgress: (Float) -> Unit): Uri {
        val settings = project.export
        val composition = withContext(Dispatchers.Default) {
            CompositionFactory.build(context, project, settings.shortSide, exportFps = settings.fps)
        } ?: throw ExportFailedException("Nothing to export.")
        val (width, height) = project.canvas.pixelSize(settings.shortSide)
        val temp = File(context.cacheDir, "$TEMP_DIR/${System.currentTimeMillis()}.mp4")
        temp.parentFile?.mkdirs()
        try {
            render(composition, temp, settings.codec, settings.videoBitrate(width, height), onProgress)
            return withContext(Dispatchers.IO) { saveToGallery(temp, project.name) }
        } finally {
            temp.delete()
        }
    }

    private suspend fun render(
        composition: Composition,
        target: File,
        codec: VideoCodec,
        bitrate: Int,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                .build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(if (codec == VideoCodec.HEVC) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        AppLog.error("export_error", exportException, fields = arrayOf("code" to exportException.errorCodeName))
                        if (continuation.isActive) {
                            continuation.resumeWithException(ExportFailedException("Export failed.", exportException))
                        }
                    }
                })
                .build()
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!continuation.isActive) return
                    if (transformer.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        onProgress(holder.progress / PERCENT)
                    }
                    mainHandler.postDelayed(this, PROGRESS_POLL_MS)
                }
            }
            continuation.invokeOnCancellation {
                mainHandler.removeCallbacks(poll)
                mainHandler.post { transformer.cancel() }
            }
            transformer.start(composition, target.absolutePath)
            mainHandler.post(poll)
        }
    }

    /** Copies the render into the shared Movies folder so it shows in the gallery. */
    private fun saveToGallery(source: File, projectName: String): Uri {
        val displayName = fileName(projectName)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, MimeTypes.VIDEO_MP4)
        }
        val legacyFile: File?
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$GALLERY_FOLDER")
            values.put(MediaStore.Video.Media.IS_PENDING, 1)
            legacyFile = null
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), GALLERY_FOLDER)
            if (!folder.isDirectory && !folder.mkdirs()) throw ExportFailedException("Could not create the gallery folder.")
            legacyFile = File(folder, displayName)
            values.put(MediaStore.Video.Media.DATA, legacyFile.absolutePath)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw ExportFailedException("Could not save to the gallery.")
        try {
            val sink = if (legacyFile != null) legacyFile.outputStream() else resolver.openOutputStream(uri)
            sink?.use { out -> source.inputStream().use { it.copyTo(out) } }
                ?: throw ExportFailedException("Could not save to the gallery.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw ExportFailedException("Could not save to the gallery.", e)
        }
        return uri
    }

    private fun fileName(projectName: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safe = projectName.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(MAX_NAME_CHARS).ifEmpty { "video" }
        return "${safe}_$stamp.mp4"
    }

    private companion object {
        const val TEMP_DIR = "exports"
        const val GALLERY_FOLDER = "LayerCut"
        const val PROGRESS_POLL_MS = 250L
        const val PERCENT = 100f
        const val MAX_NAME_CHARS = 40
    }
}

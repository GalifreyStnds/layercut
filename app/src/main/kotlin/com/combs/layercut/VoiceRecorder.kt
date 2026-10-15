package com.combs.layercut

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.io.IOException

/** Records microphone audio to an AAC file. Main thread only. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null

    val isRecording: Boolean get() = recorder != null

    /** Starts recording into [target]. Returns false if the microphone could not be opened. */
    fun start(target: File): Boolean {
        val next = createRecorder()
        return try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioSamplingRate(SAMPLE_RATE)
            next.setAudioEncodingBitRate(BIT_RATE)
            next.setOutputFile(target.absolutePath)
            next.prepare()
            next.start()
            recorder = next
            true
        } catch (e: IOException) {
            AppLog.error("record_start_failed", e)
            next.release()
            false
        } catch (e: IllegalStateException) {
            AppLog.error("record_start_failed", e)
            next.release()
            false
        }
    }

    /** Stops and releases the recorder. Returns false when nothing usable was captured. */
    fun stop(): Boolean {
        val active = recorder ?: return false
        recorder = null
        return try {
            active.stop()
            true
        } catch (e: RuntimeException) {
            // Raised when the recording was too short to produce a file.
            AppLog.warn("record_stop_failed", fields = arrayOf("error" to e.javaClass.simpleName))
            false
        } finally {
            active.release()
        }
    }

    private fun createRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val BIT_RATE = 128_000
    }
}

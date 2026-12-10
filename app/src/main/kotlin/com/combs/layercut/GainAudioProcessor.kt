package com.combs.layercut

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.combs.layercut.core.ClipMath
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Applies [ClipMath.fadeGain] (volume plus linear fades, the same maths as the preview) to 16-bit audio.
 * Time is counted from the first sample this processor sees, which is the start of the clip.
 */
@UnstableApi
class GainAudioProcessor(
    private val volume: Float,
    private val fadeInMs: Long,
    private val fadeOutMs: Long,
    private val totalMs: Long,
) : BaseAudioProcessor() {
    private var framesSeen = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining())
        val channels = inputAudioFormat.channelCount
        val sampleRate = inputAudioFormat.sampleRate
        while (inputBuffer.remaining() >= BYTES_PER_SAMPLE * channels) {
            val gain = ClipMath.fadeGain(volume, fadeInMs, fadeOutMs, totalMs, framesSeen * MS_PER_SECOND / sampleRate)
            repeat(channels) {
                val scaled = (inputBuffer.short * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                output.putShort(scaled.toShort())
            }
            framesSeen++
        }
        output.flip()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onFlush() {
        framesSeen = 0L
    }

    private companion object {
        const val BYTES_PER_SAMPLE = 2
        const val MS_PER_SECOND = 1_000f
    }
}

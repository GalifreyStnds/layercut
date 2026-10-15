package com.combs.layercut

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Applies a constant volume plus linear fade in and fade out to 16-bit audio.
 * Time is counted from the first sample this processor sees, which is the start of the clip.
 */
@UnstableApi
class GainAudioProcessor(
    private val volume: Float,
    private val fadeInUs: Long,
    private val fadeOutUs: Long,
    private val totalUs: Long,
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
            val gain = gainAt(framesSeen * US_PER_SECOND / sampleRate)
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

    private fun gainAt(positionUs: Long): Float {
        var gain = volume
        if (fadeInUs > 0 && positionUs < fadeInUs) gain *= positionUs.toFloat() / fadeInUs
        val remainingUs = totalUs - positionUs
        if (fadeOutUs > 0 && remainingUs < fadeOutUs) gain *= (remainingUs.toFloat() / fadeOutUs).coerceAtLeast(0f)
        return gain
    }

    private companion object {
        const val BYTES_PER_SAMPLE = 2
        const val US_PER_SECOND = 1_000_000L
    }
}

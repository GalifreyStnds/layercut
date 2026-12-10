package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** The export's per-frame gain. Values match what the old export processor produced. */
class FadeGainTest {
    private val eps = 1e-4f
    private fun gain(volume: Float = 1f, fadeIn: Long = 0, fadeOut: Long = 0, elapsed: Float) =
        ClipMath.fadeGain(volume, fadeIn, fadeOut, 4_000, elapsed)

    @Test
    fun noFadeIsVolume() {
        assertEquals(1f, gain(elapsed = 0f), eps)
        assertEquals(0.5f, gain(volume = 0.5f, elapsed = 2_000f), eps)
        assertEquals(2f, gain(volume = 2f, elapsed = 3_999f), eps)
    }

    @Test
    fun fadeInRampsFromZero() {
        assertEquals(0f, gain(fadeIn = 1_000, elapsed = 0f), eps)
        assertEquals(0.25f, gain(fadeIn = 1_000, elapsed = 250f), eps)
        assertEquals(1f, gain(fadeIn = 1_000, elapsed = 1_000f), eps)
    }

    @Test
    fun fadeOutRampsToZero() {
        assertEquals(1f, gain(fadeOut = 1_000, elapsed = 3_000f), eps)
        assertEquals(0.5f, gain(fadeOut = 1_000, elapsed = 3_500f), eps)
        assertEquals(0f, gain(fadeOut = 1_000, elapsed = 4_000f), eps)
        assertEquals(0f, gain(fadeOut = 1_000, elapsed = 4_500f), eps)
    }

    @Test
    fun bothFadesAndVolumeMultiply() {
        assertEquals(0.4f * 0.5f, gain(volume = 0.4f, fadeIn = 1_000, fadeOut = 1_000, elapsed = 500f), eps)
        assertEquals(0.4f * 0.25f, gain(volume = 0.4f, fadeIn = 1_000, fadeOut = 1_000, elapsed = 3_750f), eps)
        assertEquals(0.4f, gain(volume = 0.4f, fadeIn = 1_000, fadeOut = 1_000, elapsed = 2_000f), eps)
    }

    @Test
    fun overlappingFadesOnShortClip() = assertEquals(0.25f, ClipMath.fadeGain(1f, 1_000, 1_000, 1_000, 500f), eps)

    @Test
    fun mutedIsVolumeZero() = assertEquals(0f, gain(volume = 0f, fadeIn = 1_000, elapsed = 2_000f), eps)
}

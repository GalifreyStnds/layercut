package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FilterMatricesTest {
    private val eps = 1e-4f

    /** Applies a column-major matrix to (r, g, b, 1). */
    private fun apply(m: FloatArray, r: Float, g: Float, b: Float): Triple<Float, Float, Float> = Triple(
        m[0] * r + m[4] * g + m[8] * b + m[12],
        m[1] * r + m[5] * g + m[9] * b + m[13],
        m[2] * r + m[6] * g + m[10] * b + m[14],
    )

    @Test
    fun nonePresetHasNoMatrix() = assertNull(FilterMatrices.forPreset(FilterPreset.NONE))

    @Test
    fun everyOtherPresetIsAFullMatrix() {
        for (preset in FilterPreset.entries.filter { it != FilterPreset.NONE }) {
            val m = FilterMatrices.forPreset(preset)!!
            assertEquals(16, m.size)
            assertEquals(1f, m[15])
        }
    }

    @Test
    fun blackAndWhiteMakesChannelsEqual() {
        val (r, g, b) = apply(FilterMatrices.forPreset(FilterPreset.BLACK_WHITE)!!, 0.8f, 0.2f, 0.4f)
        assertEquals(r, g, eps)
        assertEquals(g, b, eps)
    }

    @Test
    fun saturationOneIsIdentity() {
        val (r, g, b) = apply(FilterMatrices.saturation(1f), 0.3f, 0.6f, 0.9f)
        assertEquals(0.3f, r, eps)
        assertEquals(0.6f, g, eps)
        assertEquals(0.9f, b, eps)
    }

    @Test
    fun invertFlipsEachChannel() {
        val (r, g, b) = apply(FilterMatrices.forPreset(FilterPreset.INVERT)!!, 0f, 0.25f, 1f)
        assertEquals(1f, r, eps)
        assertEquals(0.75f, g, eps)
        assertEquals(0f, b, eps)
    }

    @Test
    fun fadedLiftsBlacks() {
        val (r, _, _) = apply(FilterMatrices.forPreset(FilterPreset.FADED)!!, 0f, 0f, 0f)
        assertEquals(0.10f, r, eps)
    }

    @Test
    fun warmPushesRedUpAndBlueDown() {
        val (r, _, b) = apply(FilterMatrices.forPreset(FilterPreset.WARM)!!, 0.5f, 0.5f, 0.5f)
        assert(r > 0.5f && b < 0.5f)
    }
}

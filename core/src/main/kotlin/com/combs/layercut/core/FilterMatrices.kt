package com.combs.layercut.core

/**
 * Colour matrices for the filter presets and adjustments. Each is a 4x4 column-major matrix applied to
 * (red, green, blue, 1), so the fourth column adds a constant to each colour channel.
 */
object FilterMatrices {
    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    /** Null when the preset leaves the picture unchanged. */
    fun forPreset(preset: FilterPreset): FloatArray? = when (preset) {
        FilterPreset.NONE -> null
        FilterPreset.BLACK_WHITE -> saturation(0f)
        FilterPreset.SEPIA -> rows(
            0.393f, 0.769f, 0.189f, 0f,
            0.349f, 0.686f, 0.168f, 0f,
            0.272f, 0.534f, 0.131f, 0f,
        )
        FilterPreset.WARM -> rows(
            1.10f, 0f, 0f, 0.02f,
            0f, 1.0f, 0f, 0f,
            0f, 0f, 0.88f, -0.02f,
        )
        FilterPreset.COOL -> rows(
            0.90f, 0f, 0f, -0.02f,
            0f, 1.0f, 0f, 0f,
            0f, 0f, 1.12f, 0.02f,
        )
        FilterPreset.VIVID -> saturation(1.45f)
        FilterPreset.FADED -> rows(
            0.85f, 0f, 0f, 0.10f,
            0f, 0.85f, 0f, 0.10f,
            0f, 0f, 0.85f, 0.10f,
        )
        FilterPreset.INVERT -> rows(
            -1f, 0f, 0f, 1f,
            0f, -1f, 0f, 1f,
            0f, 0f, -1f, 1f,
        )
    }

    /** Saturation 0 is grey, 1 is unchanged, above 1 is stronger colour. */
    fun saturation(amount: Float): FloatArray {
        val inverse = 1f - amount
        return rows(
            inverse * LUMA_R + amount, inverse * LUMA_G, inverse * LUMA_B, 0f,
            inverse * LUMA_R, inverse * LUMA_G + amount, inverse * LUMA_B, 0f,
            inverse * LUMA_R, inverse * LUMA_G, inverse * LUMA_B + amount, 0f,
        )
    }

    /** Builds a column-major matrix from the three colour rows. Each row is (r, g, b, offset). */
    private fun rows(
        rr: Float, rg: Float, rb: Float, ro: Float,
        gr: Float, gg: Float, gb: Float, go: Float,
        br: Float, bg: Float, bb: Float, bo: Float,
    ): FloatArray = floatArrayOf(
        rr, gr, br, 0f,
        rg, gg, bg, 0f,
        rb, gb, bb, 0f,
        ro, go, bo, 1f,
    )
}

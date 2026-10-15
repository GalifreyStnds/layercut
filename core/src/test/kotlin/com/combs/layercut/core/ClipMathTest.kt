package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClipMathTest {
    private fun base(
        fit: FitMode = FitMode.FIT,
        crop: CropRect = CropRect(),
        turns: Int = 0,
        w: Int = 1920,
        h: Int = 1080,
        duration: Long = 4_000,
    ) = Clip(
        "c", "content://c", ClipType.VIDEO, 0, 0, duration, duration,
        widthPx = w, heightPx = h, fit = fit, crop = crop, quarterTurns = turns,
    )

    private val eps = 1e-3f

    // Fit

    @Test
    fun fitLandscapeOntoPortraitCanvas() = assertEquals(0.5625f, ClipMath.fitScale(base(), 1080, 1920), eps)

    @Test
    fun fillLandscapeOntoPortraitCanvas() =
        assertEquals(1.7778f, ClipMath.fitScale(base(fit = FitMode.FILL), 1080, 1920), eps)

    @Test
    fun cropChangesFit() {
        val crop = CropRect(left = 0.25f, right = 0.25f)
        assertEquals(1.125f, ClipMath.fitScale(base(crop = crop), 1080, 1920), eps)
    }

    @Test
    fun quarterTurnSwapsDimensions() = assertEquals(1f, ClipMath.fitScale(base(turns = 1), 1080, 1920), eps)

    @Test
    fun nativeAndUnknownSizeAreUnscaled() {
        assertEquals(1f, ClipMath.fitScale(base(fit = FitMode.NATIVE), 1080, 1920))
        assertEquals(1f, ClipMath.fitScale(base(w = 0, h = 0), 1080, 1920))
        assertNull(ClipMath.visibleSize(base(w = 0, h = 0)))
    }

    // Keyframes

    @Test
    fun sampleUsesBaseTransformWithoutKeyframes() {
        val c = base().copy(transform = Transform(x = 0.3f))
        assertEquals(0.3f, ClipMath.sample(c, 1_000).x)
    }

    @Test
    fun sampleInterpolatesHoldsAndClamps() {
        val c = base().copy(
            keyframes = listOf(
                Keyframe(1_000, Transform(x = 0f, scale = 1f)),
                Keyframe(3_000, Transform(x = 1f, scale = 3f)),
            ),
        )
        assertEquals(0f, ClipMath.sample(c, 0).x)
        assertEquals(0.5f, ClipMath.sample(c, 2_000).x, eps)
        assertEquals(2f, ClipMath.sample(c, 2_000).scale, eps)
        assertEquals(1f, ClipMath.sample(c, 4_000).x)
    }

    // Animations

    @Test
    fun fadeInRampsOpacity() {
        val c = base().copy(animIn = ClipAnimation(AnimationType.FADE, 1_000))
        assertEquals(0f, ClipMath.effective(c, 0).opacity, eps)
        assertEquals(0.5f, ClipMath.effective(c, 500).opacity, eps)
        assertEquals(1f, ClipMath.effective(c, 1_000).opacity, eps)
    }

    @Test
    fun fadeOutRampsDownToEnd() {
        val c = base().copy(animOut = ClipAnimation(AnimationType.FADE, 1_000))
        assertEquals(1f, ClipMath.effective(c, 3_000).opacity, eps)
        assertEquals(0.5f, ClipMath.effective(c, 3_500).opacity, eps)
        assertEquals(0.25f, ClipMath.effective(c, 3_750).opacity, eps)
    }

    @Test
    fun zoomInStartsHalfSizeAndFadesIn() {
        val c = base().copy(animIn = ClipAnimation(AnimationType.ZOOM, 1_000))
        val start = ClipMath.effective(c, 0)
        assertEquals(0.5f, start.scale, eps)
        assertEquals(0f, start.opacity, eps)
        assertEquals(1f, ClipMath.effective(c, 1_000).scale, eps)
    }

    @Test
    fun slideDirectionsMoveFromAndToTheRightSide() {
        fun slideIn(type: AnimationType) = ClipMath.effective(base().copy(animIn = ClipAnimation(type, 1_000)), 0)
        fun slideOut(type: AnimationType) =
            ClipMath.effective(base().copy(animOut = ClipAnimation(type, 1_000)), 3_999)
        assertEquals(2f, slideIn(AnimationType.SLIDE_LEFT).x, eps)
        assertEquals(-2f, slideIn(AnimationType.SLIDE_RIGHT).x, eps)
        assertEquals(-2f, slideIn(AnimationType.SLIDE_UP).y, eps)
        assertEquals(2f, slideIn(AnimationType.SLIDE_DOWN).y, eps)
        assertEquals(-2f, slideOut(AnimationType.SLIDE_LEFT).x, 0.01f)
        assertEquals(2f, slideOut(AnimationType.SLIDE_RIGHT).x, 0.01f)
    }

    @Test
    fun animationLengthIsCappedAtHalfTheClip() {
        val c = base(duration = 1_000).copy(animIn = ClipAnimation(AnimationType.FADE, 5_000))
        assertEquals(1f, ClipMath.effective(c, 500).opacity, eps)
        assertEquals(0.5f, ClipMath.effective(c, 250).opacity, eps)
    }

    @Test
    fun animationMultipliesKeyframedOpacity() {
        val c = base().copy(
            transform = Transform(opacity = 0.5f),
            animIn = ClipAnimation(AnimationType.FADE, 1_000),
        )
        assertEquals(0.25f, ClipMath.effective(c, 500).opacity, eps)
    }
}

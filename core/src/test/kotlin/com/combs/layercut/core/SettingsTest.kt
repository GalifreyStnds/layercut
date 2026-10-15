package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsTest {
    private val eps = 1e-4f

    @Test
    fun canvasSizesMatchSocialFormats() {
        assertEquals(1080 to 1920, CanvasAspect.PORTRAIT_9_16.pixelSize(1080))
        assertEquals(1920 to 1080, CanvasAspect.LANDSCAPE_16_9.pixelSize(1080))
        assertEquals(1080 to 1350, CanvasAspect.PORTRAIT_4_5.pixelSize(1080))
        assertEquals(1080 to 1080, CanvasAspect.SQUARE.pixelSize(1080))
        assertEquals(960 to 720, CanvasAspect.LANDSCAPE_4_3.pixelSize(720))
    }

    @Test
    fun canvasSizesAreAlwaysEven() {
        for (aspect in CanvasAspect.entries) {
            for (side in ExportSettings.SHORT_SIDE_OPTIONS) {
                val (w, h) = aspect.pixelSize(side)
                assertEquals(0, w % 2)
                assertEquals(0, h % 2)
            }
        }
    }

    @Test
    fun bitrateFollowsQualityAndCodec() {
        assertEquals(7_464_960, ExportSettings().videoBitrate(1080, 1920))
        assertEquals(4_976_640, ExportSettings(quality = Quality.MEDIUM).videoBitrate(1080, 1920))
        assertEquals(3_110_400, ExportSettings(quality = Quality.LOW).videoBitrate(1080, 1920))
        assertEquals(5_225_472, ExportSettings(codec = VideoCodec.HEVC).videoBitrate(1080, 1920))
    }

    @Test
    fun exportSettingsRejectUnsupportedValues() {
        assertFailsWith<IllegalArgumentException> { ExportSettings(shortSide = 999) }
        assertFailsWith<IllegalArgumentException> { ExportSettings(fps = 29) }
    }

    @Test
    fun watermarkPlacesInEveryCorner() {
        fun mark(corner: Corner) = Watermark(
            enabled = true, uri = "content://w", widthPx = 200, heightPx = 100,
            corner = corner, widthFraction = 0.2f, marginFraction = 0.05f,
        ).placement(1000, 2000)
        val br = mark(Corner.BOTTOM_RIGHT)
        assertEquals(0.7f, br.x, eps)
        assertEquals(-0.9f, br.y, eps)
        assertEquals(1f, br.scale, eps)
        val tl = mark(Corner.TOP_LEFT)
        assertEquals(-0.7f, tl.x, eps)
        assertEquals(0.9f, tl.y, eps)
        assertEquals(0.7f, mark(Corner.TOP_RIGHT).x, eps)
        assertEquals(-0.9f, mark(Corner.BOTTOM_LEFT).y, eps)
    }

    @Test
    fun watermarkNeedsEnabledUriAndSize() {
        assertFalse(Watermark().isUsable)
        assertFalse(Watermark(enabled = true, uri = "x").isUsable)
        assertTrue(Watermark(enabled = true, uri = "x", widthPx = 10, heightPx = 10).isUsable)
    }

    @Test
    fun watermarkRejectsOutOfRangeValues() {
        assertFailsWith<IllegalArgumentException> { Watermark(widthFraction = 0.9f) }
        assertFailsWith<IllegalArgumentException> { Watermark(opacity = 1.5f) }
        assertFailsWith<IllegalArgumentException> { Watermark(marginFraction = 0.5f) }
    }

    @Test
    fun modelRejectsBadValues() {
        assertFailsWith<IllegalArgumentException> { Transform(scale = 0f) }
        assertFailsWith<IllegalArgumentException> { CropRect(left = 0.6f, right = 0.6f) }
        assertFailsWith<IllegalArgumentException> { Adjustments(brightness = 2f) }
        assertFailsWith<IllegalArgumentException> { TextSpec("") }
    }
}

package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayersTest {
    private val eps = 1e-3f

    private fun video(id: String, blur: Boolean = false, fit: FitMode = FitMode.FIT) = Clip(
        id, "content://$id", ClipType.VIDEO, 0, 0, 4_000, 4_000,
        widthPx = 1920, heightPx = 1080, blurBackground = blur, fit = fit,
    )

    private fun image(id: String) = Clip(id, "content://$id", ClipType.IMAGE, 0, 0, 2_000, null, widthPx = 400, heightPx = 400)

    private val noMark = Watermark()

    @Test
    fun emptyProjectHasNoLayers() = assertTrue(Layers.from(Project.empty()).isEmpty())

    private fun Project.contentLayers() = Layers.from(this).filter { it.role == LayerRole.CONTENT || it.role == LayerRole.BACKDROP }

    @Test
    fun clockIsFirstAndBackgroundIsLast() {
        val layers = Layers.from(Timeline.addClip(Project.empty(), "v0", video("a")))
        assertEquals(LayerRole.CLOCK, layers.first().role)
        assertEquals(LayerRole.BACKGROUND, layers.last().role)
        assertEquals(3, layers.size)
    }

    @Test
    fun clockIsInvisibleAndSpansProject() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a"))
        val clock = Layers.from(p).first()
        assertEquals(4_000L, clock.clips.single().durationMs)
        assertEquals(0f, Layers.placementAt(clock, 100, 1080, 1920, noMark)!!.alpha)
    }

    @Test
    fun backgroundFillsTheCanvasExactly() {
        val p = Timeline.addClip(Project.empty().copy(canvas = CanvasAspect.PORTRAIT_4_5), "v0", video("a"))
        val background = Layers.from(p).last()
        val clip = background.clips.single()
        assertEquals(16, clip.widthPx)
        assertEquals(20, clip.heightPx)
        val spot = Layers.placementAt(background, 100, 1080, 1350, noMark)!!
        assertEquals(67.5f, spot.scale, eps)
        assertEquals(1f, spot.alpha, eps)
    }

    @Test
    fun topTrackComesFirst() {
        var p = Timeline.addClip(Project.empty(), "v0", video("base"))
        p = Timeline.addClip(p, "v2", image("top"))
        assertEquals(listOf("top", "base"), p.contentLayers().map { it.clips.first().id })
    }

    @Test
    fun backdropSitsDirectlyUnderItsTrack() {
        var p = Timeline.addClip(Project.empty(), "v0", video("base", blur = true))
        p = Timeline.addClip(p, "v1", image("over"))
        val layers = p.contentLayers()
        assertEquals(listOf(LayerRole.CONTENT, LayerRole.CONTENT, LayerRole.BACKDROP), layers.map { it.role })
        assertEquals(listOf("over", "base", "base"), layers.map { it.clips.first().id })
    }

    @Test
    fun backdropSkippedWhenFillingOrNotRequested() {
        val fill = Timeline.addClip(Project.empty(), "v0", video("a", blur = true, fit = FitMode.FILL))
        assertEquals(1, fill.contentLayers().size)
        val plain = Timeline.addClip(Project.empty(), "v0", video("a"))
        assertEquals(1, plain.contentLayers().size)
    }

    @Test
    fun watermarkIsTheTopLayerWhenUsable() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a"))
        p = p.copy(watermark = Watermark(enabled = true, uri = "content://w", widthPx = 100, heightPx = 100))
        val layers = Layers.from(p)
        assertEquals(LayerRole.WATERMARK, layers[1].role)
        assertEquals(4_000L, layers[1].clips.single().durationMs)
        assertEquals(4, layers.size)
    }

    @Test
    fun disabledWatermarkAddsNoLayer() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a"))
        p = p.copy(watermark = Watermark(enabled = false, uri = "content://w", widthPx = 100, heightPx = 100))
        assertTrue(Layers.from(p).none { it.role == LayerRole.WATERMARK })
    }

    @Test
    fun placementIsNullWhereNothingPlays() {
        val p = Timeline.addClip(Project.empty(), "v0", image("a"), atMs = 1_000)
        val layer = p.contentLayers().single()
        assertNull(Layers.placementAt(layer, 500, 1080, 1920, noMark))
        assertNotNull(Layers.placementAt(layer, 1_000, 1080, 1920, noMark))
        assertNull(Layers.placementAt(layer, 3_000, 1080, 1920, noMark))
    }

    @Test
    fun contentPlacementCombinesFitUserScaleAndPosition() {
        val clip = video("a").copy(transform = Transform(x = 0.2f, y = -0.1f, scale = 2f, rotationDeg = 10f, opacity = 0.5f))
        val p = Timeline.addClip(Project.empty(), "v0", clip)
        val spot = Layers.placementAt(p.contentLayers().single(), 100, 1080, 1920, noMark)!!
        assertEquals(1.125f, spot.scale, eps)
        assertEquals(0.2f, spot.x, eps)
        assertEquals(-0.1f, spot.y, eps)
        assertEquals(10f, spot.rotationDeg, eps)
        assertEquals(0.5f, spot.alpha, eps)
    }

    @Test
    fun backdropFillsCanvasAndIgnoresUserTransform() {
        val clip = video("a", blur = true).copy(transform = Transform(x = 0.5f, scale = 2f))
        val p = Timeline.addClip(Project.empty(), "v0", clip)
        val backdrop = Layers.from(p).first { it.role == LayerRole.BACKDROP }
        val spot = Layers.placementAt(backdrop, 100, 1080, 1920, noMark)!!
        assertEquals(1.7778f, spot.scale, eps)
        assertEquals(0f, spot.x, eps)
        assertEquals(0f, spot.rotationDeg, eps)
    }

    @Test
    fun animationsShowUpInPlacement() {
        val clip = video("a").copy(animIn = ClipAnimation(AnimationType.FADE, 1_000))
        val p = Timeline.addClip(Project.empty(), "v0", clip)
        val layer = p.contentLayers().single()
        assertEquals(0.5f, Layers.placementAt(layer, 500, 1080, 1920, noMark)!!.alpha, eps)
    }

    @Test
    fun watermarkPlacementUsesCornerAndOpacity() {
        val mark = Watermark(
            enabled = true, uri = "content://w", widthPx = 200, heightPx = 100,
            widthFraction = 0.2f, marginFraction = 0.05f, opacity = 0.6f,
        )
        val p = Timeline.addClip(Project.empty(), "v0", video("a")).copy(watermark = mark)
        val layer = Layers.from(p).first { it.role == LayerRole.WATERMARK }
        val spot = Layers.placementAt(layer, 10, 1000, 2000, mark)!!
        assertEquals(0.7f, spot.x, eps)
        assertEquals(-0.9f, spot.y, eps)
        assertEquals(0.6f, spot.alpha, eps)
    }
}

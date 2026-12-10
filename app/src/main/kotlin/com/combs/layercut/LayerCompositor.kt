package com.combs.layercut

import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.common.util.UnstableApi
import com.combs.layercut.core.Anchor
import com.combs.layercut.core.Layer
import com.combs.layercut.core.Layers
import com.combs.layercut.core.Watermark

/**
 * Places each layer on the canvas. Compositor input N is layer N from [Layers.from], so the media
 * built in [CompositionFactory] and the placement here always agree. Where a layer has no clip the
 * input is fully transparent, which hides the black frames Media3 produces for gaps.
 */
@UnstableApi
class LayerCompositor(
    private val canvas: Size,
    layers: List<Layer>,
    watermark: Watermark,
) : VideoCompositorSettings {
    @Volatile private var layers: List<Layer> = layers
    @Volatile private var watermark: Watermark = watermark
    private val hidden: OverlaySettings = StaticOverlaySettings.Builder().setAlphaScale(0f).build()

    /**
     * Swaps in new placements while the player keeps running. The layer list must have the same shape
     * as the one the media was built from, which holds whenever [com.combs.layercut.core.previewKey] is unchanged.
     */
    fun update(layers: List<Layer>, watermark: Watermark) {
        this.layers = layers
        this.watermark = watermark
    }

    override fun getOutputSize(inputSizes: List<Size>): Size = canvas

    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        val currentLayers = layers
        val layer = currentLayers.getOrNull(inputId) ?: return hidden
        val timeMs = presentationTimeUs / US_PER_MS
        val spot = Layers.placementAt(layer, timeMs, canvas.width, canvas.height, watermark) ?: return hidden
        // Slides and offsets can leave the canvas, but Media3 rejects anchors outside -1 to 1.
        val x = Anchor.of(spot.x, spot.halfWidth) ?: return hidden
        val y = Anchor.of(spot.y, spot.halfHeight) ?: return hidden
        return StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(x.background, y.background)
            .setOverlayFrameAnchor(x.overlay, y.overlay)
            .setScale(spot.scale, spot.scale)
            // Media3 rotates counterclockwise. The editor stores clockwise degrees.
            .setRotationDegrees(-spot.rotationDeg)
            .setAlphaScale(spot.alpha)
            .build()
    }

    private companion object {
        const val US_PER_MS = 1_000L
    }
}

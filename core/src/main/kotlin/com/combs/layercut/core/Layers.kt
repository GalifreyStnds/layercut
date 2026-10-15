package com.combs.layercut.core

/** What a rendering layer is for. */
enum class LayerRole {
    /** A visual track as the user arranged it. */
    CONTENT,

    /** Blurred, canvas-filling copies of clips that asked for a blurred background. Sits under its track. */
    BACKDROP,

    /** The watermark image, drawn over everything. */
    WATERMARK,
}

/** Where to draw a layer's picture on the canvas. Position is canvas-normalized, rotation is clockwise degrees. */
data class Placement(val x: Float, val y: Float, val scale: Float, val rotationDeg: Float, val alpha: Float)

/** One compositor input: a lane of clips drawn together. Clips never overlap within a layer. */
data class Layer(val role: LayerRole, val clips: List<Clip>)

/**
 * Turns a [Project] into the ordered layers the compositor draws. The order here is the single source
 * of truth for both building media and placing it: layer N feeds compositor input N.
 * The first layer is the top of the picture.
 */
object Layers {
    private const val WATERMARK_ID = "watermark"

    fun from(project: Project): List<Layer> {
        val visual = project.tracks.filter { it.kind == TrackKind.VISUAL && it.clips.isNotEmpty() }
        if (visual.isEmpty()) return emptyList()
        val layers = mutableListOf<Layer>()
        if (project.watermark.isUsable) layers += Layer(LayerRole.WATERMARK, listOf(watermarkClip(project)))
        for (track in visual.asReversed()) {
            layers += Layer(LayerRole.CONTENT, track.clips)
            val backdrop = track.clips.filter { it.blurBackground && it.type != ClipType.TEXT && it.fit == FitMode.FIT }
            if (backdrop.isNotEmpty()) layers += Layer(LayerRole.BACKDROP, backdrop)
        }
        return layers
    }

    /** Where [layer] draws at [timeMs] on the timeline, or null when nothing is showing. */
    fun placementAt(layer: Layer, timeMs: Long, canvasW: Int, canvasH: Int, watermark: Watermark): Placement? {
        val clip = layer.clips.firstOrNull { timeMs >= it.timelineStartMs && timeMs < it.timelineEndMs } ?: return null
        if (layer.role == LayerRole.WATERMARK) {
            val spot = watermark.placement(canvasW, canvasH)
            return Placement(spot.x, spot.y, spot.scale, 0f, watermark.opacity)
        }
        val effective = ClipMath.effective(clip, timeMs - clip.timelineStartMs)
        if (layer.role == LayerRole.BACKDROP) {
            val fill = ClipMath.fitScale(clip.copy(fit = FitMode.FILL), canvasW, canvasH)
            return Placement(0f, 0f, fill, 0f, effective.opacity)
        }
        val scale = ClipMath.fitScale(clip, canvasW, canvasH) * effective.scale
        return Placement(effective.x, effective.y, scale, effective.rotationDeg, effective.opacity)
    }

    private fun watermarkClip(project: Project): Clip = Clip(
        id = WATERMARK_ID,
        uri = project.watermark.uri,
        type = ClipType.IMAGE,
        timelineStartMs = 0L,
        sourceInMs = 0L,
        durationMs = project.durationMs.coerceAtLeast(1L),
        sourceLengthMs = null,
        widthPx = project.watermark.widthPx,
        heightPx = project.watermark.heightPx,
    )
}

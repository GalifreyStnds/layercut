package com.combs.layercut.core

/** What a rendering layer is for. */
enum class LayerRole {
    /**
     * An invisible layer that spans the whole project and always sits on top. Media3 builds each output
     * frame around the first layer's frames, so this keeps frames flowing for the full length.
     */
    CLOCK,

    /** A visual track as the user arranged it. */
    CONTENT,

    /** Blurred, canvas-filling copies of clips that asked for a blurred background. Sits under its track. */
    BACKDROP,

    /** The watermark image, drawn over all content. */
    WATERMARK,

    /** A solid colour fill behind everything. It also guarantees the canvas size even with one clip. */
    BACKGROUND,
}

/** Where to draw a layer's picture on the canvas. Position is canvas-normalized, rotation is clockwise degrees. */
data class Placement(
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotationDeg: Float,
    val alpha: Float,
    /** Half the drawn size in canvas-normalized units, before rotation. */
    val halfWidth: Float = 0f,
    val halfHeight: Float = 0f,
)

/**
 * One axis of a position, split into the two anchors Media3 accepts, each within -1 to 1.
 * The drawn center is [background] - [overlay] * half size.
 */
data class Anchor(val background: Float, val overlay: Float) {
    companion object {
        /** Null when [center] is so far out that the picture is entirely off the canvas. */
        fun of(center: Float, half: Float): Anchor? {
            val background = center.coerceIn(-1f, 1f)
            val excess = background - center
            if (excess == 0f) return Anchor(background, 0f)
            // ponytail: ignores rotation, so a tilted corner can vanish a few frames early.
            return if (kotlin.math.abs(excess) < half) Anchor(background, excess / half) else null
        }
    }
}

/** One compositor input: a lane of clips drawn together. Clips never overlap within a layer. */
data class Layer(val role: LayerRole, val clips: List<Clip>)

/**
 * Turns a [Project] into the ordered layers the compositor draws. The order here is the single source
 * of truth for both building media and placing it: layer N feeds compositor input N.
 * The first layer is the top of the picture.
 */
object Layers {
    private const val WATERMARK_ID = "watermark"
    private const val CLOCK_ID = "clock"
    private const val BACKGROUND_ID = "background"

    /** Background images are this many pixels per aspect-ratio unit, so they match the canvas shape exactly. */
    const val BACKGROUND_UNIT_PX = 4

    /**
     * The layers for [project]. A preview skips the blurred backdrops, because each one decodes its
     * clip a second time, which is the most expensive thing the preview can do.
     */
    fun from(project: Project, includeBackdrops: Boolean = true): List<Layer> {
        val visual = project.tracks.filter { it.kind == TrackKind.VISUAL && it.clips.isNotEmpty() }
        if (visual.isEmpty()) return emptyList()
        val layers = mutableListOf<Layer>()
        layers += Layer(LayerRole.CLOCK, listOf(spanClip(project, CLOCK_ID, 1, 1)))
        if (project.watermark.isUsable) layers += Layer(LayerRole.WATERMARK, listOf(watermarkClip(project)))
        for (track in visual.asReversed()) {
            layers += Layer(LayerRole.CONTENT, track.clips)
            val backdrop = track.clips.filter { it.blurBackground && it.type != ClipType.TEXT && it.fit == FitMode.FIT }
            if (includeBackdrops && backdrop.isNotEmpty()) layers += Layer(LayerRole.BACKDROP, backdrop)
        }
        layers += Layer(
            LayerRole.BACKGROUND,
            listOf(
                spanClip(
                    project, BACKGROUND_ID,
                    project.canvas.widthRatio * BACKGROUND_UNIT_PX, project.canvas.heightRatio * BACKGROUND_UNIT_PX,
                ),
            ),
        )
        return layers
    }

    /** Where [layer] draws at [timeMs] on the timeline, or null when nothing is showing. */
    fun placementAt(layer: Layer, timeMs: Long, canvasW: Int, canvasH: Int, watermark: Watermark): Placement? {
        val clip = layer.clips.firstOrNull { timeMs >= it.timelineStartMs && timeMs < it.timelineEndMs } ?: return null
        if (layer.role == LayerRole.CLOCK) return Placement(0f, 0f, 1f, 0f, 0f)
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
        val size = ClipMath.visibleSize(clip)
        return Placement(
            effective.x, effective.y, scale, effective.rotationDeg, effective.opacity,
            halfWidth = (size?.first ?: 0f) * scale / canvasW,
            halfHeight = (size?.second ?: 0f) * scale / canvasH,
        )
    }

    private fun watermarkClip(project: Project): Clip =
        spanClip(project, WATERMARK_ID, project.watermark.widthPx, project.watermark.heightPx, project.watermark.uri)

    /** An image that lasts the whole project. The caller supplies the picture for generated layers. */
    private fun spanClip(project: Project, id: String, widthPx: Int, heightPx: Int, uri: String = ""): Clip = Clip(
        id = id,
        uri = uri,
        type = ClipType.IMAGE,
        timelineStartMs = 0L,
        sourceInMs = 0L,
        durationMs = project.durationMs.coerceAtLeast(1L),
        sourceLengthMs = null,
        widthPx = widthPx,
        heightPx = heightPx,
    )
}

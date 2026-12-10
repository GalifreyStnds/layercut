package com.combs.layercut.core

import kotlin.math.max
import kotlin.math.min

/** Geometry, animation and sound-level maths. Audio gain is shared by the preview and the export. */
object ClipMath {
    /** Slide animations travel this far in canvas-normalized units, which is one full frame width or height. */
    private const val SLIDE_DISTANCE = 2f
    private const val ZOOM_START = 0.5f

    /**
     * Sound level at [timeMs] on the timeline after volume, mute and fades. Zero outside the clip.
     * May exceed 1 when the clip is boosted.
     */
    fun audioGain(clip: Clip, timelineMs: Long): Float {
        if (clip.muted || timelineMs < clip.timelineStartMs || timelineMs >= clip.timelineEndMs) return 0f
        return fadeGain(clip.volume, clip.fadeInMs, clip.fadeOutMs, clip.durationMs, (timelineMs - clip.timelineStartMs).toFloat())
    }

    /**
     * [volume] times a linear fade in and fade out, [elapsedMs] into a clip [durationMs] long.
     * The export calls this once per audio frame, so it takes fractional milliseconds.
     */
    fun fadeGain(volume: Float, fadeInMs: Long, fadeOutMs: Long, durationMs: Long, elapsedMs: Float): Float {
        val fadeIn = if (fadeInMs > 0) (elapsedMs / fadeInMs).coerceIn(0f, 1f) else 1f
        val fadeOut = if (fadeOutMs > 0) ((durationMs - elapsedMs) / fadeOutMs).coerceIn(0f, 1f) else 1f
        return volume * fadeIn * fadeOut
    }

    /** The clip's transform at [timeMs] (clip-relative), from keyframes when present. */
    fun sample(clip: Clip, timeMs: Long): Transform {
        val frames = clip.keyframes
        if (frames.isEmpty()) return clip.transform
        if (timeMs <= frames.first().timeMs) return frames.first().transform
        if (timeMs >= frames.last().timeMs) return frames.last().transform
        val nextIndex = frames.indexOfFirst { it.timeMs > timeMs }
        val before = frames[nextIndex - 1]
        val after = frames[nextIndex]
        val t = (timeMs - before.timeMs).toFloat() / (after.timeMs - before.timeMs)
        return lerp(before.transform, after.transform, t)
    }

    /** [sample] plus the in and out animations. This is what actually gets drawn. */
    fun effective(clip: Clip, timeMs: Long): Transform {
        var out = sample(clip, timeMs)
        val limit = clip.durationMs / 2
        val inLength = min(clip.animIn.durationMs, limit)
        val outLength = min(clip.animOut.durationMs, limit)
        if (clip.animIn.type != AnimationType.NONE && inLength > 0 && timeMs < inLength) {
            out = animate(out, clip.animIn.type, (timeMs.toFloat() / inLength).coerceIn(0f, 1f), entering = true)
        }
        val remaining = clip.durationMs - timeMs
        if (clip.animOut.type != AnimationType.NONE && outLength > 0 && remaining < outLength) {
            out = animate(out, clip.animOut.type, (remaining.toFloat() / outLength).coerceIn(0f, 1f), entering = false)
        }
        return out
    }

    /** Size of the clip after crop and quarter turns, in source pixels. Null when the size is unknown. */
    fun visibleSize(clip: Clip): Pair<Float, Float>? {
        if (clip.widthPx <= 0 || clip.heightPx <= 0) return null
        val w = clip.widthPx * (1f - clip.crop.left - clip.crop.right)
        val h = clip.heightPx * (1f - clip.crop.top - clip.crop.bottom)
        return if (clip.quarterTurns % 2 == 1) h to w else w to h
    }

    /** Factor that sizes the clip's visible frame to the canvas under its [FitMode]. */
    fun fitScale(clip: Clip, canvasW: Int, canvasH: Int): Float {
        val size = visibleSize(clip) ?: return 1f
        val (w, h) = size
        val byWidth = canvasW / w
        val byHeight = canvasH / h
        return when (clip.fit) {
            FitMode.FIT -> min(byWidth, byHeight)
            FitMode.FILL -> max(byWidth, byHeight)
            FitMode.NATIVE -> 1f
        }
    }

    private fun animate(base: Transform, type: AnimationType, progress: Float, entering: Boolean): Transform {
        val away = (1f - progress) * SLIDE_DISTANCE
        val sign = if (entering) 1f else -1f
        return when (type) {
            AnimationType.NONE -> base
            AnimationType.FADE -> base.copy(opacity = base.opacity * progress)
            AnimationType.ZOOM -> base.copy(
                scale = base.scale * (ZOOM_START + (1f - ZOOM_START) * progress),
                opacity = base.opacity * progress,
            )
            AnimationType.SLIDE_LEFT -> base.copy(x = base.x + sign * away)
            AnimationType.SLIDE_RIGHT -> base.copy(x = base.x - sign * away)
            AnimationType.SLIDE_UP -> base.copy(y = base.y - sign * away)
            AnimationType.SLIDE_DOWN -> base.copy(y = base.y + sign * away)
        }
    }

    private fun lerp(a: Transform, b: Transform, t: Float): Transform = Transform(
        x = a.x + (b.x - a.x) * t,
        y = a.y + (b.y - a.y) * t,
        scale = a.scale + (b.scale - a.scale) * t,
        rotationDeg = a.rotationDeg + (b.rotationDeg - a.rotationDeg) * t,
        opacity = (a.opacity + (b.opacity - a.opacity) * t).coerceIn(0f, 1f),
    )
}

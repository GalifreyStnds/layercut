package com.combs.layercut.core

/** An empty stretch on one track. [startMs] is inclusive, [endMs] exclusive. */
data class Gap(val trackId: String, val startMs: Long, val endMs: Long) {
    init {
        require(endMs > startMs) { "A gap must have positive length." }
    }

    val lengthMs: Long get() = endMs - startMs

    fun contains(positionMs: Long): Boolean = positionMs >= startMs && positionMs < endMs
}

/**
 * Premiere-style ripple operations and snapping. Pure functions like [Timeline].
 * Ripple edits shift every later clip on the same track so no new gap appears.
 */
object Ripple {
    /** Gaps before, between and after nothing: the stretch after the last clip is not a gap. */
    fun gaps(track: Track): List<Gap> {
        val result = mutableListOf<Gap>()
        var cursor = 0L
        for (clip in track.clips.sortedBy { it.timelineStartMs }) {
            if (clip.timelineStartMs > cursor) result += Gap(track.id, cursor, clip.timelineStartMs)
            cursor = maxOf(cursor, clip.timelineEndMs)
        }
        return result
    }

    fun gapAt(track: Track, positionMs: Long): Gap? = gaps(track).firstOrNull { it.contains(positionMs) }

    /** Removes the gap that starts at [gapStartMs] by pulling every later clip left. */
    fun deleteGap(project: Project, trackId: String, gapStartMs: Long): Project {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: fail("Unknown track.")
        val gap = gaps(track).firstOrNull { it.startMs == gapStartMs } ?: fail("There is no gap there.")
        return shiftFrom(project, track, gap.endMs, -gap.lengthMs)
    }

    /** Removes every gap on the track so clips sit back to back from zero. */
    fun closeAllGaps(project: Project, trackId: String): Project {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: fail("Unknown track.")
        var cursor = 0L
        val packed = track.clips.sortedBy { it.timelineStartMs }.map {
            val moved = it.copy(timelineStartMs = cursor)
            cursor = moved.timelineEndMs
            moved
        }
        return replace(project, track.copy(clips = packed))
    }

    /** Deletes a clip and pulls later clips on its track left by the clip's length. */
    fun rippleDelete(project: Project, clipId: String): Project {
        val (track, clip) = project.findClip(clipId) ?: fail("Unknown clip.")
        val without = replace(project, track.copy(clips = track.clips.filterNot { it.id == clipId }))
        val fresh = without.tracks.first { it.id == track.id }
        return shiftFrom(without, fresh, clip.timelineEndMs, -clip.durationMs)
    }

    /** Cuts everything before [playheadMs] off a clip and closes the hole it leaves. */
    fun trimStartToPlayhead(project: Project, clipId: String, playheadMs: Long): Project {
        val (track, clip) = project.findClip(clipId) ?: fail("Unknown clip.")
        if (playheadMs <= clip.timelineStartMs || playheadMs >= clip.timelineEndMs) fail("The playhead is not inside the clip.")
        val removed = playheadMs - clip.timelineStartMs
        val trimmed = Timeline.trimStart(project, clipId, playheadMs)
        val fresh = trimmed.tracks.first { it.id == track.id }
        val later = shiftFrom(trimmed, fresh, clip.timelineEndMs, -removed, exceptId = clipId)
        return Timeline.moveClip(later, clipId, clip.timelineStartMs)
    }

    /** Cuts everything after [playheadMs] off a clip and pulls later clips left. */
    fun trimEndToPlayhead(project: Project, clipId: String, playheadMs: Long): Project {
        val (track, clip) = project.findClip(clipId) ?: fail("Unknown clip.")
        if (playheadMs <= clip.timelineStartMs || playheadMs >= clip.timelineEndMs) fail("The playhead is not inside the clip.")
        val removed = clip.timelineEndMs - playheadMs
        val trimmed = Timeline.trimEnd(project, clipId, playheadMs)
        val fresh = trimmed.tracks.first { it.id == track.id }
        return shiftFrom(trimmed, fresh, clip.timelineEndMs, -removed)
    }

    /**
     * Edit points worth snapping to: time zero, the playhead, and every clip edge on every
     * track except the clip being dragged.
     */
    fun snapPoints(project: Project, playheadMs: Long, excludeClipId: String? = null): List<Long> {
        val points = sortedSetOf(0L, playheadMs.coerceAtLeast(0L))
        for (track in project.tracks) for (clip in track.clips) {
            if (clip.id == excludeClipId) continue
            points += clip.timelineStartMs
            points += clip.timelineEndMs
        }
        return points.toList()
    }

    /** Nearest point within [thresholdMs] of [valueMs], or null when nothing is close enough. */
    fun snap(valueMs: Long, points: List<Long>, thresholdMs: Long): Long? =
        points.minByOrNull { kotlin.math.abs(it - valueMs) }
            ?.takeIf { kotlin.math.abs(it - valueMs) <= thresholdMs }

    /**
     * Snaps a dragged span. Either edge may snap, the closer one wins. Returns the adjusted
     * start and the point snapped to, or null when neither edge is in range.
     */
    fun snapSpan(startMs: Long, durationMs: Long, points: List<Long>, thresholdMs: Long): Pair<Long, Long>? {
        val toStart = snap(startMs, points, thresholdMs)
        val toEnd = snap(startMs + durationMs, points, thresholdMs)
        val startDist = toStart?.let { kotlin.math.abs(it - startMs) }
        val endDist = toEnd?.let { kotlin.math.abs(it - (startMs + durationMs)) }
        return when {
            startDist == null && endDist == null -> null
            endDist == null || (startDist != null && startDist <= endDist) -> toStart!! to toStart
            else -> (toEnd!! - durationMs) to toEnd
        }
    }

    private fun shiftFrom(project: Project, track: Track, fromMs: Long, deltaMs: Long, exceptId: String? = null): Project {
        val shifted = track.clips.map {
            if (it.id != exceptId && it.timelineStartMs >= fromMs) it.copy(timelineStartMs = it.timelineStartMs + deltaMs) else it
        }
        return replace(project, track.copy(clips = shifted.sortedBy { it.timelineStartMs }))
    }

    private fun replace(project: Project, updated: Track): Project =
        project.copy(tracks = project.tracks.map { if (it.id == updated.id) updated else it })

    private fun fail(message: String): Nothing = throw TimelineException(message)
}

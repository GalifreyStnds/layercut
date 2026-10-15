package com.combs.layercut.core

/**
 * Pure edit operations. Every function returns a new [Project] and never mutates its input.
 * Invalid edits throw [TimelineException]. Nothing is changed when an edit fails.
 */
object Timeline {
    /** Shortest clip the editor allows. Prevents zero-length and unselectable slivers. */
    const val MIN_CLIP_MS = 100L

    /**
     * Adds [clip] to the track [trackId]. When [atMs] is null the clip is appended to the end of the track.
     * The clip's own start is ignored and replaced by the resolved position.
     */
    fun addClip(project: Project, trackId: String, clip: Clip, atMs: Long? = null): Project {
        val track = requireTrack(project, trackId)
        requireCompatible(track, clip)
        val start = atMs ?: track.endMs
        if (start < 0) fail("Start position must not be negative.")
        if (clip.durationMs < MIN_CLIP_MS) fail("Clip is shorter than the minimum length.")
        val placed = clip.copy(timelineStartMs = start)
        requireFree(track, placed, ignoreId = null)
        return replaceTrack(project, track.copy(clips = sorted(track.clips + placed)))
    }

    fun removeClip(project: Project, clipId: String): Project {
        val (track, _) = requireClip(project, clipId)
        return replaceTrack(project, track.copy(clips = track.clips.filterNot { it.id == clipId }))
    }

    /**
     * Splits a clip in two at [atMs] on the timeline. Both halves keep the source continuous.
     * @param newId produces the id for the right half.
     */
    fun splitClip(project: Project, clipId: String, atMs: Long, newId: () -> String): Project {
        val (track, clip) = requireClip(project, clipId)
        val leftDuration = atMs - clip.timelineStartMs
        val rightDuration = clip.timelineEndMs - atMs
        if (leftDuration < MIN_CLIP_MS || rightDuration < MIN_CLIP_MS) {
            fail("Split point leaves a piece shorter than the minimum length.")
        }
        val left = clip.copy(durationMs = leftDuration)
        val right = clip.copy(
            id = newId(),
            timelineStartMs = atMs,
            sourceInMs = if (clip.type == ClipType.IMAGE) 0L else clip.sourceInMs + leftDuration,
            durationMs = rightDuration,
        )
        val clips = track.clips.filterNot { it.id == clipId } + left + right
        return replaceTrack(project, track.copy(clips = sorted(clips)))
    }

    /**
     * Moves the left edge of a clip to [newStartMs]. The right edge stays put.
     * Video and audio cannot extend left past the start of their source.
     */
    fun trimStart(project: Project, clipId: String, newStartMs: Long): Project {
        val (track, clip) = requireClip(project, clipId)
        val delta = newStartMs - clip.timelineStartMs
        val newDuration = clip.durationMs - delta
        if (newStartMs < 0) fail("Start position must not be negative.")
        if (newDuration < MIN_CLIP_MS) fail("Trim leaves the clip shorter than the minimum length.")
        val newSourceIn = if (clip.type == ClipType.IMAGE) 0L else clip.sourceInMs + delta
        if (newSourceIn < 0) fail("Cannot extend the clip before the start of its source.")
        val updated = clip.copy(timelineStartMs = newStartMs, sourceInMs = newSourceIn, durationMs = newDuration)
        return commit(project, track, clip, updated)
    }

    /**
     * Moves the right edge of a clip to [newEndMs]. The left edge stays put.
     * Video and audio cannot extend past the end of their source.
     */
    fun trimEnd(project: Project, clipId: String, newEndMs: Long): Project {
        val (track, clip) = requireClip(project, clipId)
        val newDuration = newEndMs - clip.timelineStartMs
        if (newDuration < MIN_CLIP_MS) fail("Trim leaves the clip shorter than the minimum length.")
        val limit = clip.sourceLengthMs
        if (limit != null && clip.sourceInMs + newDuration > limit) {
            fail("Cannot extend the clip past the end of its source.")
        }
        return commit(project, track, clip, clip.copy(durationMs = newDuration))
    }

    /** Moves a clip to [newStartMs], optionally onto another compatible track. */
    fun moveClip(project: Project, clipId: String, newStartMs: Long, toTrackId: String? = null): Project {
        val (fromTrack, clip) = requireClip(project, clipId)
        if (newStartMs < 0) fail("Start position must not be negative.")
        val target = if (toTrackId == null) fromTrack else requireTrack(project, toTrackId)
        requireCompatible(target, clip)
        val moved = clip.copy(timelineStartMs = newStartMs)
        requireFree(target, moved, ignoreId = clip.id)
        val withoutOriginal = replaceTrack(project, fromTrack.copy(clips = fromTrack.clips.filterNot { it.id == clipId }))
        val freshTarget = requireTrack(withoutOriginal, target.id)
        return replaceTrack(withoutOriginal, freshTarget.copy(clips = sorted(freshTarget.clips + moved)))
    }

    /** Clips playing at [positionMs], paired with their track index. Start is inclusive, end is exclusive. */
    fun clipsAt(project: Project, positionMs: Long): List<Pair<Int, Clip>> =
        project.tracks.flatMapIndexed { index, track ->
            track.clips
                .filter { positionMs >= it.timelineStartMs && positionMs < it.timelineEndMs }
                .map { index to it }
        }

    private fun commit(project: Project, track: Track, original: Clip, updated: Clip): Project {
        requireFree(track, updated, ignoreId = original.id)
        val clips = track.clips.map { if (it.id == original.id) updated else it }
        return replaceTrack(project, track.copy(clips = sorted(clips)))
    }

    private fun requireTrack(project: Project, trackId: String): Track =
        project.tracks.firstOrNull { it.id == trackId } ?: fail("Unknown track.")

    private fun requireClip(project: Project, clipId: String): Pair<Track, Clip> =
        project.findClip(clipId) ?: fail("Unknown clip.")

    private fun requireCompatible(track: Track, clip: Clip) {
        val ok = when (track.kind) {
            TrackKind.VISUAL -> clip.type == ClipType.VIDEO || clip.type == ClipType.IMAGE
            TrackKind.AUDIO -> clip.type == ClipType.AUDIO
        }
        if (!ok) fail("This clip type cannot go on that track.")
    }

    private fun requireFree(track: Track, candidate: Clip, ignoreId: String?) {
        val clash = track.clips.any {
            it.id != ignoreId &&
                candidate.timelineStartMs < it.timelineEndMs &&
                candidate.timelineEndMs > it.timelineStartMs
        }
        if (clash) fail("Clips cannot overlap on the same track.")
    }

    private fun replaceTrack(project: Project, updated: Track): Project =
        Project(project.tracks.map { if (it.id == updated.id) updated else it })

    private fun sorted(clips: List<Clip>): List<Clip> = clips.sortedBy { it.timelineStartMs }

    private fun fail(message: String): Nothing = throw TimelineException(message)
}

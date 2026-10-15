package com.combs.layercut.core

import kotlin.math.roundToLong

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
        val placed = guarded { clip.copy(timelineStartMs = start) }
        requireFree(track, placed, ignoreId = null)
        return replaceTrack(project, track.copy(clips = sorted(track.clips + placed)))
    }

    fun removeClip(project: Project, clipId: String): Project {
        val (track, _) = requireClip(project, clipId)
        return replaceTrack(project, track.copy(clips = track.clips.filterNot { it.id == clipId }))
    }

    /**
     * Splits a clip in two at [atMs] on the timeline. Both halves keep the source continuous,
     * keyframes are divided with a boundary keyframe on each side, and the in animation stays
     * with the left half while the out animation moves to the right half.
     * @param newId produces the id for the right half.
     */
    fun splitClip(project: Project, clipId: String, atMs: Long, newId: () -> String): Project {
        val (track, clip) = requireClip(project, clipId)
        val (left, right) = splitPieces(clip, atMs, newId())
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
        val sourceDelta = if (clip.hasSourceTimeline) scaled(delta, clip.speed) else 0L
        val newSourceIn = clip.sourceInMs + sourceDelta
        if (newSourceIn < 0) fail("Cannot extend the clip before the start of its source.")
        val updated = guarded {
            clip.copy(
                timelineStartMs = newStartMs,
                sourceInMs = newSourceIn,
                durationMs = newDuration,
                keyframes = keyframesAfterTrimStart(clip, delta),
            )
        }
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
        if (limit != null && clip.sourceInMs + scaled(newDuration, clip.speed) > limit) {
            fail("Cannot extend the clip past the end of its source.")
        }
        val updated = guarded { clip.copy(durationMs = newDuration, keyframes = keyframesAfterTrimEnd(clip, newDuration)) }
        return commit(project, track, clip, updated)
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

    /**
     * Earliest start at or after [desiredMs] where a clip of [durationMs] fits on [track].
     * Clips with id [ignoreId] are treated as absent.
     */
    fun findFreeStart(track: Track, desiredMs: Long, durationMs: Long, ignoreId: String? = null): Long {
        var start = desiredMs.coerceAtLeast(0L)
        for (other in track.clips.filter { it.id != ignoreId }.sortedBy { it.timelineStartMs }) {
            val clashes = start < other.timelineEndMs && start + durationMs > other.timelineStartMs
            if (clashes) start = other.timelineEndMs
        }
        return start
    }

    /** Applies [change] to one clip. The result must still fit its track and satisfy every clip rule. */
    fun updateClip(project: Project, clipId: String, change: (Clip) -> Clip): Project {
        val (track, clip) = requireClip(project, clipId)
        val updated = guarded { change(clip) }
        if (updated.id != clip.id || updated.type != clip.type) fail("An edit cannot change what a clip is.")
        if (updated.durationMs < MIN_CLIP_MS) fail("Clip is shorter than the minimum length.")
        return commit(project, track, clip, updated)
    }

    /**
     * Changes playback speed while keeping the same piece of source. The clip gets shorter when
     * sped up and longer when slowed down. Keyframes stretch with it. Images and text cannot change speed.
     */
    fun setSpeed(project: Project, clipId: String, speed: Float): Project {
        val (track, clip) = requireClip(project, clipId)
        if (!clip.hasSourceTimeline) fail("Only video and audio can change speed.")
        if (speed !in Clip.MIN_SPEED..Clip.MAX_SPEED) fail("Speed is out of range.")
        val newDuration = (clip.sourceSpanMs / speed.toDouble()).roundToLong()
        if (newDuration < MIN_CLIP_MS) fail("That speed leaves the clip shorter than the minimum length.")
        val ratio = newDuration.toDouble() / clip.durationMs
        val stretched = clip.keyframes
            .map { it.copy(timeMs = (it.timeMs * ratio).roundToLong().coerceIn(0L, newDuration)) }
            .distinctBy { it.timeMs }
        val updated = guarded { clip.copy(speed = speed, durationMs = newDuration, keyframes = stretched) }
        return commit(project, track, clip, updated)
    }

    /** Places a copy of a clip at the first free spot at or after the original's end on the same track. */
    fun duplicateClip(project: Project, clipId: String, newId: () -> String): Project {
        val (track, clip) = requireClip(project, clipId)
        val start = findFreeStart(track, clip.timelineEndMs, clip.durationMs)
        val copy = guarded { clip.copy(id = newId(), timelineStartMs = start) }
        return replaceTrack(project, track.copy(clips = sorted(track.clips + copy)))
    }

    /**
     * Copies the sound of a video clip onto an audio track at the same position and mutes the video.
     * Fails when the clip has no sound to give, is already muted, or no audio track is free at that spot.
     */
    fun detachAudio(project: Project, clipId: String, newId: () -> String): Project {
        val (_, clip) = requireClip(project, clipId)
        if (clip.type != ClipType.VIDEO) fail("Only video clips carry sound to detach.")
        if (clip.muted) fail("This clip's sound is already detached or muted.")
        val audioClip = guarded {
            Clip(
                id = newId(),
                uri = clip.uri,
                type = ClipType.AUDIO,
                timelineStartMs = clip.timelineStartMs,
                sourceInMs = clip.sourceInMs,
                durationMs = clip.durationMs,
                sourceLengthMs = clip.sourceLengthMs,
                speed = clip.speed,
                volume = clip.volume,
                fadeInMs = clip.fadeInMs,
                fadeOutMs = clip.fadeOutMs,
            )
        }
        val slot = project.tracks.firstOrNull { it.kind == TrackKind.AUDIO && isFree(it, audioClip, null) }
            ?: fail("No audio track is free at that position.")
        val withAudio = replaceTrack(project, slot.copy(clips = sorted(slot.clips + audioClip)))
        return updateClip(withAudio, clipId) { it.copy(muted = true) }
    }

    /**
     * Freezes the frame at [atMs] of a video clip for [stillMs]. The clip is split, a still image clip
     * holding [stillUri] is inserted, and everything after the split moves later by [stillMs].
     * The first id from [newId] goes to the right half and the second to the still.
     */
    fun insertFreezeFrame(
        project: Project,
        clipId: String,
        atMs: Long,
        stillMs: Long,
        stillUri: String,
        newId: () -> String,
    ): Project {
        val (track, clip) = requireClip(project, clipId)
        if (clip.type != ClipType.VIDEO) fail("Only video clips can freeze a frame.")
        if (stillMs < MIN_CLIP_MS) fail("Freeze frame is shorter than the minimum length.")
        val (left, right) = splitPieces(clip, atMs, newId())
        val still = guarded {
            Clip(
                id = newId(),
                uri = stillUri,
                type = ClipType.IMAGE,
                timelineStartMs = atMs,
                sourceInMs = 0L,
                durationMs = stillMs,
                sourceLengthMs = null,
                widthPx = clip.widthPx,
                heightPx = clip.heightPx,
                transform = ClipMath.sample(clip, atMs - clip.timelineStartMs),
                crop = clip.crop,
                quarterTurns = clip.quarterTurns,
                flipH = clip.flipH,
                flipV = clip.flipV,
                fit = clip.fit,
                blurBackground = clip.blurBackground,
                filter = clip.filter,
                adjustments = clip.adjustments,
            )
        }
        val others = track.clips.filterNot { it.id == clipId }.map {
            if (it.timelineStartMs >= clip.timelineEndMs) it.copy(timelineStartMs = it.timelineStartMs + stillMs) else it
        }
        val shiftedRight = right.copy(timelineStartMs = right.timelineStartMs + stillMs)
        return replaceTrack(project, track.copy(clips = sorted(others + left + still + shiftedRight)))
    }

    /** Sets or replaces the keyframe at [timeMs] (clip-relative). */
    fun upsertKeyframe(project: Project, clipId: String, timeMs: Long, transform: Transform): Project {
        val (_, clip) = requireClip(project, clipId)
        if (timeMs !in 0..clip.durationMs) fail("Keyframe must sit inside the clip.")
        val kept = clip.keyframes.filterNot { it.timeMs == timeMs }
        val next = (kept + Keyframe(timeMs, transform)).sortedBy { it.timeMs }
        return updateClip(project, clipId) { it.copy(keyframes = next) }
    }

    fun removeKeyframe(project: Project, clipId: String, timeMs: Long): Project {
        val (_, clip) = requireClip(project, clipId)
        if (clip.keyframes.none { it.timeMs == timeMs }) fail("No keyframe at that time.")
        return updateClip(project, clipId) { c -> c.copy(keyframes = c.keyframes.filterNot { it.timeMs == timeMs }) }
    }

    /**
     * Moves a clip on the canvas. A clip with keyframes records a keyframe at [timeMs];
     * a clip without keyframes changes its base transform.
     */
    fun applyTransformAt(project: Project, clipId: String, timeMs: Long, transform: Transform): Project {
        val (_, clip) = requireClip(project, clipId)
        return if (clip.keyframes.isEmpty()) {
            updateClip(project, clipId) { it.copy(transform = transform) }
        } else {
            upsertKeyframe(project, clipId, timeMs.coerceIn(0L, clip.durationMs), transform)
        }
    }

    private fun splitPieces(clip: Clip, atMs: Long, rightId: String): Pair<Clip, Clip> {
        val leftDuration = atMs - clip.timelineStartMs
        val rightDuration = clip.timelineEndMs - atMs
        if (leftDuration < MIN_CLIP_MS || rightDuration < MIN_CLIP_MS) {
            fail("Split point leaves a piece shorter than the minimum length.")
        }
        val (leftFrames, rightFrames) = splitKeyframes(clip, leftDuration)
        return guarded {
            val left = clip.copy(
                durationMs = leftDuration,
                keyframes = leftFrames,
                animOut = ClipAnimation(),
                fadeOutMs = 0L,
            )
            val right = clip.copy(
                id = rightId,
                timelineStartMs = atMs,
                sourceInMs = if (clip.hasSourceTimeline) clip.sourceInMs + scaled(leftDuration, clip.speed) else 0L,
                durationMs = rightDuration,
                keyframes = rightFrames,
                animIn = ClipAnimation(),
                fadeInMs = 0L,
            )
            left to right
        }
    }

    private fun splitKeyframes(clip: Clip, leftDuration: Long): Pair<List<Keyframe>, List<Keyframe>> {
        if (clip.keyframes.isEmpty()) return emptyList<Keyframe>() to emptyList()
        val boundary = ClipMath.sample(clip, leftDuration)
        val left = clip.keyframes.filter { it.timeMs <= leftDuration }.toMutableList()
        if (left.none { it.timeMs == leftDuration }) left += Keyframe(leftDuration, boundary)
        val right = clip.keyframes.filter { it.timeMs >= leftDuration }
            .map { it.copy(timeMs = it.timeMs - leftDuration) }
            .toMutableList()
        if (right.none { it.timeMs == 0L }) right.add(0, Keyframe(0L, boundary))
        return left to right
    }

    private fun keyframesAfterTrimStart(clip: Clip, delta: Long): List<Keyframe> {
        if (clip.keyframes.isEmpty()) return emptyList()
        if (delta <= 0) return clip.keyframes.map { it.copy(timeMs = it.timeMs - delta) }
        val kept = clip.keyframes.filter { it.timeMs >= delta }.map { it.copy(timeMs = it.timeMs - delta) }.toMutableList()
        if (kept.none { it.timeMs == 0L }) kept.add(0, Keyframe(0L, ClipMath.sample(clip, delta)))
        return kept
    }

    private fun keyframesAfterTrimEnd(clip: Clip, newDuration: Long): List<Keyframe> {
        if (clip.keyframes.none { it.timeMs > newDuration }) return clip.keyframes
        val kept = clip.keyframes.filter { it.timeMs <= newDuration }.toMutableList()
        if (kept.none { it.timeMs == newDuration }) kept += Keyframe(newDuration, ClipMath.sample(clip, newDuration))
        return kept
    }

    private fun scaled(timeMs: Long, speed: Float): Long = (timeMs * speed.toDouble()).roundToLong()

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
            TrackKind.VISUAL -> clip.type != ClipType.AUDIO
            TrackKind.AUDIO -> clip.type == ClipType.AUDIO
        }
        if (!ok) fail("This clip type cannot go on that track.")
    }

    private fun isFree(track: Track, candidate: Clip, ignoreId: String?): Boolean =
        track.clips.none {
            it.id != ignoreId &&
                candidate.timelineStartMs < it.timelineEndMs &&
                candidate.timelineEndMs > it.timelineStartMs
        }

    private fun requireFree(track: Track, candidate: Clip, ignoreId: String?) {
        if (!isFree(track, candidate, ignoreId)) fail("Clips cannot overlap on the same track.")
    }

    private fun replaceTrack(project: Project, updated: Track): Project =
        project.copy(tracks = project.tracks.map { if (it.id == updated.id) updated else it })

    private fun sorted(clips: List<Clip>): List<Clip> = clips.sortedBy { it.timelineStartMs }

    /** Clip construction rules throw IllegalArgumentException. Surface them as edit failures. */
    private inline fun <T> guarded(block: () -> T): T =
        try {
            block()
        } catch (e: IllegalArgumentException) {
            fail(e.message ?: "That edit is not allowed.")
        }

    private fun fail(message: String): Nothing = throw TimelineException(message)
}

package com.combs.layercut.core

/** What a clip contains. Drives which track kinds can hold it. */
enum class ClipType { VIDEO, IMAGE, AUDIO }

/** Visual tracks hold video and image clips. Audio tracks hold audio clips. */
enum class TrackKind { VISUAL, AUDIO }

/**
 * One piece of media placed on a track.
 *
 * All times are milliseconds.
 *
 * @property timelineStartMs where the clip begins on the timeline.
 * @property sourceInMs offset into the source media where playback starts. Always 0 for images.
 * @property durationMs how long the clip plays on the timeline.
 * @property sourceLengthMs full length of the source. Null for images, which have no fixed length.
 */
data class Clip(
    val id: String,
    val uri: String,
    val type: ClipType,
    val timelineStartMs: Long,
    val sourceInMs: Long,
    val durationMs: Long,
    val sourceLengthMs: Long?,
) {
    val timelineEndMs: Long get() = timelineStartMs + durationMs
    val sourceOutMs: Long get() = sourceInMs + durationMs

    init {
        require(durationMs > 0) { "Clip duration must be positive." }
        require(timelineStartMs >= 0) { "Clip start must not be negative." }
        require(sourceInMs >= 0) { "Source offset must not be negative." }
        if (type == ClipType.IMAGE) {
            require(sourceLengthMs == null) { "Images have no source length." }
        } else {
            require(sourceLengthMs != null) { "Video and audio clips need a source length." }
            require(sourceOutMs <= sourceLengthMs) { "Clip extends past the end of its source." }
        }
    }
}

/** An ordered lane of non-overlapping clips. Clips are always sorted by start time. */
data class Track(
    val id: String,
    val kind: TrackKind,
    val clips: List<Clip> = emptyList(),
) {
    val endMs: Long get() = clips.maxOfOrNull { it.timelineEndMs } ?: 0L
}

/**
 * The whole edit. Track order is layer order: index 0 is the base layer,
 * higher visual indexes draw on top of lower ones.
 */
data class Project(val tracks: List<Track>) {
    val durationMs: Long get() = tracks.maxOfOrNull { it.endMs } ?: 0L

    fun findClip(clipId: String): Pair<Track, Clip>? {
        for (track in tracks) {
            val clip = track.clips.firstOrNull { it.id == clipId }
            if (clip != null) return track to clip
        }
        return null
    }

    companion object {
        const val VISUAL_TRACK_COUNT = 3
        const val AUDIO_TRACK_COUNT = 1

        /** An empty project: 3 visual layers (base first) and 1 audio track. */
        fun empty(): Project {
            val visual = (0 until VISUAL_TRACK_COUNT).map { Track("v$it", TrackKind.VISUAL) }
            val audio = (0 until AUDIO_TRACK_COUNT).map { Track("a$it", TrackKind.AUDIO) }
            return Project(visual + audio)
        }
    }
}

/** Raised when an edit would break a timeline rule. The message is safe to log, not to show raw. */
class TimelineException(message: String) : RuntimeException(message)

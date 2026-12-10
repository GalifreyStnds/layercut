package com.combs.layercut.core

import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/** What a clip contains. Drives which track kinds can hold it. TEXT covers titles and stickers. */
enum class ClipType { VIDEO, IMAGE, AUDIO, TEXT }

/** Visual tracks hold video, image, and text clips. Audio tracks hold audio clips. */
enum class TrackKind { VISUAL, AUDIO }

/** How a visual clip is sized against the canvas before its own scale is applied. */
enum class FitMode { FIT, FILL, NATIVE }

enum class FilterPreset { NONE, BLACK_WHITE, SEPIA, WARM, COOL, VIVID, FADED, INVERT }

enum class AnimationType { NONE, FADE, ZOOM, SLIDE_LEFT, SLIDE_RIGHT, SLIDE_UP, SLIDE_DOWN }

/**
 * Where a clip sits on the canvas. [x] and [y] are in canvas-normalized units where the frame
 * spans -1 to 1 on both axes (y up). [scale] multiplies the fitted size. [opacity] is 0 to 1.
 */
@Serializable
data class Transform(
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val opacity: Float = 1f,
) {
    init {
        require(scale > 0f) { "Scale must be positive." }
        require(opacity in 0f..1f) { "Opacity must be between 0 and 1." }
    }
}

/** A transform pinned to a moment, measured in milliseconds from the start of its clip. */
@Serializable
data class Keyframe(val timeMs: Long, val transform: Transform)

/** Fractions of the source frame removed from each edge. */
@Serializable
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f,
) {
    init {
        require(left >= 0f && top >= 0f && right >= 0f && bottom >= 0f) { "Crop values must not be negative." }
        require(left + right <= MAX_CROP && top + bottom <= MAX_CROP) { "Crop removes too much of the frame." }
    }

    val isNone: Boolean get() = left == 0f && top == 0f && right == 0f && bottom == 0f

    companion object {
        const val MAX_CROP = 0.9f
    }
}

@Serializable
data class ClipAnimation(
    val type: AnimationType = AnimationType.NONE,
    val durationMs: Long = DEFAULT_DURATION_MS,
) {
    init {
        require(durationMs >= 0) { "Animation duration must not be negative." }
    }

    companion object {
        const val DEFAULT_DURATION_MS = 500L
    }
}

/** Brightness, contrast, and saturation offsets. 0 leaves the picture unchanged. */
@Serializable
data class Adjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
) {
    init {
        require(brightness in -1f..1f && contrast in -1f..1f && saturation in -1f..1f) {
            "Adjustments must be between -1 and 1."
        }
    }

    val isNone: Boolean get() = brightness == 0f && contrast == 0f && saturation == 0f
}

/** Content and look of a text or sticker clip. [sizeFraction] is font size as a fraction of the canvas short side. */
@Serializable
data class TextSpec(
    val text: String,
    val sizeFraction: Float = 0.08f,
    val colorArgb: Int = WHITE_ARGB,
    val backgroundArgb: Int = 0,
    val bold: Boolean = true,
) {
    init {
        require(text.isNotEmpty()) { "Text must not be empty." }
        require(sizeFraction in MIN_SIZE..MAX_SIZE) { "Text size is out of range." }
    }

    companion object {
        const val WHITE_ARGB = 0xFFFFFFFF.toInt()
        const val MIN_SIZE = 0.01f
        const val MAX_SIZE = 1.0f
    }
}

/**
 * One piece of media placed on a track. All times are milliseconds.
 *
 * @property timelineStartMs where the clip begins on the timeline.
 * @property sourceInMs offset into the source media where playback starts. Zero for images and text.
 * @property durationMs how long the clip plays on the timeline, after speed is applied.
 * @property sourceLengthMs full length of the source. Null for images and text.
 * @property speed playback speed. Only video and audio can change it.
 * @property widthPx display width of the source after rotation metadata. Zero when unknown.
 * @property keyframes when not empty, these replace [transform] as the clip's position over time.
 */
@Serializable
data class Clip(
    val id: String,
    val uri: String,
    val type: ClipType,
    val timelineStartMs: Long,
    val sourceInMs: Long,
    val durationMs: Long,
    val sourceLengthMs: Long?,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val muted: Boolean = false,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val transform: Transform = Transform(),
    val keyframes: List<Keyframe> = emptyList(),
    val crop: CropRect = CropRect(),
    val quarterTurns: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val fit: FitMode = FitMode.FIT,
    val blurBackground: Boolean = false,
    val filter: FilterPreset = FilterPreset.NONE,
    val adjustments: Adjustments = Adjustments(),
    val animIn: ClipAnimation = ClipAnimation(),
    val animOut: ClipAnimation = ClipAnimation(),
    val text: TextSpec? = null,
) {
    init {
        require(durationMs > 0) { "Clip duration must be positive." }
        require(timelineStartMs >= 0) { "Clip start must not be negative." }
        require(sourceInMs >= 0) { "Source offset must not be negative." }
        require(volume in 0f..MAX_VOLUME) { "Volume is out of range." }
        require(fadeInMs >= 0 && fadeOutMs >= 0) { "Fade lengths must not be negative." }
        require(quarterTurns in 0..3) { "Rotation must be 0 to 3 quarter turns." }
        require(widthPx >= 0 && heightPx >= 0) { "Source size must not be negative." }
        require((type == ClipType.TEXT) == (text != null)) { "Only text clips carry text." }
        if (hasSourceTimeline) {
            require(sourceLengthMs != null) { "Video and audio clips need a source length." }
            require(speed in MIN_SPEED..MAX_SPEED) { "Speed is out of range." }
            require(sourceOutMs <= sourceLengthMs + ROUNDING_TOLERANCE_MS) { "Clip extends past the end of its source." }
        } else {
            require(sourceLengthMs == null) { "Images and text have no source length." }
            require(speed == 1f) { "Only video and audio can change speed." }
        }
        require(keyframes.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs }) { "Keyframes must be in time order." }
        require(keyframes.all { it.timeMs in 0..durationMs }) { "Keyframes must sit inside the clip." }
    }

    val hasSourceTimeline: Boolean get() = type == ClipType.VIDEO || type == ClipType.AUDIO

    val isVisual: Boolean get() = type != ClipType.AUDIO

    val timelineEndMs: Long get() = timelineStartMs + durationMs

    /** How much of the source this clip consumes. Longer than [durationMs] when sped up. */
    val sourceSpanMs: Long get() = if (hasSourceTimeline) (durationMs * speed.toDouble()).roundToLong() else durationMs

    val sourceOutMs: Long get() = sourceInMs + sourceSpanMs

    companion object {
        const val MIN_SPEED = 0.1f
        const val MAX_SPEED = 10f
        const val MAX_VOLUME = 4f

        /** Splitting a sped-up clip can round each half by a millisecond. */
        const val ROUNDING_TOLERANCE_MS = 2L
    }
}

/** An ordered lane of non-overlapping clips. Clips are always sorted by start time. */
@Serializable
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
@Serializable
data class Project(
    val tracks: List<Track>,
    val id: String = "",
    val name: String = DEFAULT_NAME,
    val canvas: CanvasAspect = CanvasAspect.PORTRAIT_9_16,
    val backgroundArgb: Int = BLACK_ARGB,
    val export: ExportSettings = ExportSettings(),
    val watermark: Watermark = Watermark(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val schemaVersion: Int = SCHEMA_VERSION,
) {
    val durationMs: Long get() = tracks.maxOfOrNull { it.endMs } ?: 0L

    /** Adds any standard track a project saved by an older version lacks. Existing tracks and clips are untouched. */
    fun withStandardTracks(): Project {
        val have = tracks.map { it.id }.toSet()
        val missing = empty().tracks.filter { it.id !in have }
        return if (missing.isEmpty()) this else copy(tracks = tracks + missing)
    }

    fun findClip(clipId: String): Pair<Track, Clip>? {
        for (track in tracks) {
            val clip = track.clips.firstOrNull { it.id == clipId }
            if (clip != null) return track to clip
        }
        return null
    }

    /** Picture layers with the one drawn on top first. Later visual tracks draw over earlier ones. */
    fun visualTracksTopFirst(): List<Track> = tracks.filter { it.kind == TrackKind.VISUAL }.asReversed()

    companion object {
        const val VISUAL_TRACK_COUNT = 3
        const val AUDIO_TRACK_COUNT = 3
        const val SCHEMA_VERSION = 1
        const val DEFAULT_NAME = "Untitled"
        const val BLACK_ARGB = 0xFF000000.toInt()

        /** The bottom picture layer, where imported clips line up end to end. */
        const val BASE_TRACK_ID = "v0"

        /** The top picture layer, where titles and stickers go by default. */
        const val TEXT_TRACK_ID = "v${VISUAL_TRACK_COUNT - 1}"

        /** An empty project: 3 visual layers (base first) and 3 audio layers. */
        fun empty(): Project {
            val visual = (0 until VISUAL_TRACK_COUNT).map { Track("v$it", TrackKind.VISUAL) }
            val audio = (0 until AUDIO_TRACK_COUNT).map { Track("a$it", TrackKind.AUDIO) }
            return Project(visual + audio)
        }
    }
}

/** Raised when an edit would break a timeline rule. The message is safe to log, not to show raw. */
class TimelineException(message: String) : RuntimeException(message)

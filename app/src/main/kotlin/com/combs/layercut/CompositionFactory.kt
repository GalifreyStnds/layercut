package com.combs.layercut

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Project
import com.combs.layercut.core.Track
import com.combs.layercut.core.TrackKind

/**
 * Turns a [Project] into a Media3 [Composition]. The same Composition feeds the preview player
 * and, in Stage 2, the exporter, so what you see is what gets rendered.
 *
 * Each track becomes one sequence. Empty space before and between clips becomes a gap.
 */
@UnstableApi
object CompositionFactory {
    private const val US_PER_MS = 1_000L
    private const val IMAGE_FRAME_RATE = 30

    /**
     * Sequence order decides which layer draws on top. This flag is the single place to flip it.
     * VERIFY ON DEVICE: put a small image on layer 2 over a video on layer 1 and confirm the image is on top.
     */
    private const val FIRST_SEQUENCE_IS_BOTTOM = true

    /** Returns null when there is nothing to play. */
    fun build(project: Project): Composition? {
        val visual = project.tracks.filter { it.kind == TrackKind.VISUAL && it.clips.isNotEmpty() }
        val audio = project.tracks.filter { it.kind == TrackKind.AUDIO && it.clips.isNotEmpty() }
        val orderedVisual = if (FIRST_SEQUENCE_IS_BOTTOM) visual else visual.asReversed()
        val sequences = orderedVisual.map(::visualSequence) + audio.map(::audioSequence)
        if (sequences.isEmpty()) return null
        return Composition.Builder(sequences).build()
    }

    private fun visualSequence(track: Track): EditedMediaItemSequence {
        val hasVideo = track.clips.any { it.type == ClipType.VIDEO }
        // Video clips carry their own sound. Image-only layers have no audio to carry.
        val trackTypes = if (hasVideo) setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_VIDEO)
        return buildSequence(track, trackTypes)
    }

    private fun audioSequence(track: Track): EditedMediaItemSequence =
        buildSequence(track, setOf(C.TRACK_TYPE_AUDIO))

    private fun buildSequence(track: Track, trackTypes: Set<Int>): EditedMediaItemSequence {
        val builder = EditedMediaItemSequence.Builder(trackTypes)
        var cursorMs = 0L
        for (clip in track.clips) {
            val gapMs = clip.timelineStartMs - cursorMs
            if (gapMs > 0) builder.addGap(gapMs * US_PER_MS)
            builder.addItem(toEditedItem(clip))
            cursorMs = clip.timelineEndMs
        }
        return builder.build()
    }

    private fun toEditedItem(clip: Clip): EditedMediaItem {
        val uri = Uri.parse(clip.uri)
        return when (clip.type) {
            ClipType.IMAGE -> {
                val item = MediaItem.Builder().setUri(uri).setImageDurationMs(clip.durationMs).build()
                EditedMediaItem.Builder(item)
                    .setDurationUs(clip.durationMs * US_PER_MS)
                    .setFrameRate(IMAGE_FRAME_RATE)
                    .build()
            }
            ClipType.VIDEO, ClipType.AUDIO -> {
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.sourceInMs)
                    .setEndPositionMs(clip.sourceOutMs)
                    .build()
                val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping).build()
                EditedMediaItem.Builder(item).build()
            }
        }
    }
}

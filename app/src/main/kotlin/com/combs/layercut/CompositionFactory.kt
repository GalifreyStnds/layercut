package com.combs.layercut

import android.content.Context
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.GaussianBlur
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.FilterMatrices
import com.combs.layercut.core.Layer
import com.combs.layercut.core.LayerRole
import com.combs.layercut.core.Layers
import com.combs.layercut.core.Project
import com.combs.layercut.core.TrackKind

/**
 * Turns a [Project] into a Media3 [Composition]. The same Composition feeds the preview player
 * and the exporter, so what you see is what gets rendered. Only the canvas resolution differs.
 *
 * Every layer becomes one sequence, top layer first. Audio tracks follow the picture layers.
 * Empty space before and between clips becomes a gap. Positions, scaling, animations, and the
 * watermark are applied by [LayerCompositor].
 */
@UnstableApi
object CompositionFactory {
    private const val US_PER_MS = 1_000L
    private const val DEFAULT_FRAME_RATE = 30
    private const val DEGREES_PER_TURN = 90f
    private const val PERCENT = 100f
    private const val BACKDROP_BLUR_SIGMA = 24f

    /**
     * Builds the composition at a canvas whose shorter side is [shortSide] pixels.
     * Pass [exportFps] to cap the frame rate for export. Returns null when there is nothing to play.
     */
    fun build(
        context: Context,
        project: Project,
        shortSide: Int,
        exportFps: Int? = null,
        preview: Boolean = false,
    ): Composition? {
        val (canvasW, canvasH) = project.canvas.pixelSize(shortSide)
        val layers = Layers.from(project, includeBackdrops = !preview)
        val proxies = if (preview) ProxyStore(context) else null
        // The preview plays sound through PreviewAudioEngine, so its picture composition carries none.
        // A project with no pictures has no clock to follow, so it keeps its sound in the composition.
        val videoOnly = preview && layers.isNotEmpty()
        val audioTracks = if (videoOnly) emptyList() else project.tracks.filter { it.kind == TrackKind.AUDIO && it.clips.isNotEmpty() }
        if (layers.isEmpty() && audioTracks.isEmpty()) return null

        val text = TextRenderer(context)
        val generated = GeneratedImages(context)
        // Image layers can drive the output frame rate, so they match the export rate.
        val imageFps = maxOf(DEFAULT_FRAME_RATE, exportFps ?: DEFAULT_FRAME_RATE)
        // Every picture layer lasts the full project, so no input ends early and freezes on its last frame.
        // Empty stretches are filled with a transparent picture, never a gap. A gap has no video, and the
        // preview player only draws once every layer has a picture to show.
        val sequences = layers.map { layer ->
            buildSequence(
                clips = layer.clips,
                totalMs = project.durationMs,
                isPicture = true,
                withAudio = !videoOnly,
                toItem = { toVisualItem(it, layer, text, generated, project, canvasW, shortSide, imageFps, proxies, videoOnly) },
                fill = { ms -> imageItem(generated.transparent(), ms, emptyList(), imageFps) },
            )
        } + audioTracks.map { track ->
            buildSequence(track.clips, 0L, isPicture = false, withAudio = true, toItem = ::toAudioItem, fill = null)
        }

        // Video clips carry their own sound, and image or gap stretches need silence to stay in sync.
        // Forcing an audio track makes Media3 generate that silence. The API is deprecated in newer
        // Media3 releases in favor of track-typed sequences. Move to those when the project upgrades.
        val hasSound = !videoOnly && project.tracks.any { track ->
            track.clips.any { it.type == ClipType.AUDIO || (it.type == ClipType.VIDEO && !it.muted) }
        }
        val frameRateEffects = exportFps?.let { listOf<Effect>(FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }.orEmpty()
        @Suppress("DEPRECATION")
        return Composition.Builder(sequences)
            .setVideoCompositorSettings(LayerCompositor(Size(canvasW, canvasH), layers, project.watermark))
            .setEffects(Effects(emptyList(), frameRateEffects))
            .experimentalSetForceAudioTrack(hasSound)
            .build()
    }

    private fun buildSequence(
        clips: List<Clip>,
        totalMs: Long,
        isPicture: Boolean,
        withAudio: Boolean,
        toItem: (Clip) -> EditedMediaItem,
        fill: ((Long) -> EditedMediaItem)?,
    ): EditedMediaItemSequence {
        // Picture layers carry video clips that have sound, and may start with a picture that has none.
        // Forcing both tracks lets any mix of pictures and sounding clips share one layer. Audio tracks
        // carry sound only.
        @Suppress("DEPRECATION")
        val builder = EditedMediaItemSequence.Builder()
            .experimentalSetForceVideoTrack(isPicture)
            .experimentalSetForceAudioTrack(withAudio)
        fun pad(ms: Long) {
            if (ms <= 0) return
            if (fill != null) builder.addItem(fill(ms)) else builder.addGap(ms * US_PER_MS)
        }
        var cursorMs = 0L
        for (clip in clips.sortedBy { it.timelineStartMs }) {
            pad(clip.timelineStartMs - cursorMs)
            builder.addItem(toItem(clip))
            cursorMs = clip.timelineEndMs
        }
        pad(totalMs - cursorMs)
        return builder.build()
    }

    private fun toVisualItem(
        clip: Clip,
        layer: Layer,
        text: TextRenderer,
        generated: GeneratedImages,
        project: Project,
        canvasW: Int,
        shortSide: Int,
        imageFps: Int,
        proxies: ProxyStore?,
        muteAll: Boolean,
    ): EditedMediaItem {
        val backdrop = layer.role == LayerRole.BACKDROP
        if (layer.role == LayerRole.CLOCK) return imageItem(generated.transparent(), clip.durationMs, emptyList(), imageFps)
        if (layer.role == LayerRole.BACKGROUND) {
            val uri = generated.solid(clip.widthPx, clip.heightPx, project.backgroundArgb)
            return imageItem(uri, clip.durationMs, emptyList(), imageFps)
        }
        val effects = if (layer.role == LayerRole.WATERMARK) emptyList() else videoEffects(clip, backdrop)
        return when (clip.type) {
            ClipType.IMAGE -> imageItem(Uri.parse(clip.uri), clip.durationMs, effects, imageFps)
            ClipType.TEXT -> imageItem(text.render(requireNotNull(clip.text), canvasW, shortSide), clip.durationMs, effects, imageFps)
            ClipType.VIDEO -> mediaItem(clip, effects, removeAudio = backdrop || clip.muted || muteAll, replacement = proxies?.existing(clip.uri))
            ClipType.AUDIO -> error("Audio clips do not belong on picture layers.")
        }
    }

    private fun toAudioItem(clip: Clip): EditedMediaItem = mediaItem(clip, emptyList(), removeAudio = false)

    private fun imageItem(uri: Uri, durationMs: Long, effects: List<Effect>, frameRate: Int): EditedMediaItem {
        val item = MediaItem.Builder().setUri(uri).setImageDurationMs(durationMs).build()
        return EditedMediaItem.Builder(item)
            .setDurationUs(durationMs * US_PER_MS)
            .setFrameRate(frameRate)
            .setEffects(Effects(emptyList(), effects))
            .build()
    }

    private fun mediaItem(
        clip: Clip,
        videoEffects: List<Effect>,
        removeAudio: Boolean,
        replacement: Uri? = null,
    ): EditedMediaItem {
        // Media3 needs the full source length on every item, and a clip end that never passes it.
        val sourceLengthMs = requireNotNull(clip.sourceLengthMs)
        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(clip.sourceInMs)
            .setEndPositionMs(minOf(clip.sourceOutMs, sourceLengthMs))
            .build()
        val item = MediaItem.Builder().setUri(replacement ?: Uri.parse(clip.uri)).setClippingConfiguration(clipping).build()
        val builder = EditedMediaItem.Builder(item)
            .setDurationUs(sourceLengthMs * US_PER_MS)
            .setRemoveAudio(removeAudio)
            .setEffects(Effects(audioProcessors(clip), videoEffects))
        return builder.build()
    }

    private fun audioProcessors(clip: Clip): List<AudioProcessor> {
        val processors = mutableListOf<AudioProcessor>()
        // Speed first, so the gain and fades below work on the sped-up timeline the viewer hears.
        if (clip.speed != 1f) {
            processors += SonicAudioProcessor().apply {
                setSpeed(clip.speed)
                setPitch(1f)
            }
        }
        val volume = if (clip.muted) 0f else clip.volume
        val needsGain = volume != 1f || clip.fadeInMs > 0 || clip.fadeOutMs > 0
        if (needsGain) {
            processors += GainAudioProcessor(
                volume, clip.fadeInMs * US_PER_MS, clip.fadeOutMs * US_PER_MS, clip.durationMs * US_PER_MS,
            )
        }
        return processors
    }

    private fun videoEffects(clip: Clip, backdrop: Boolean): List<Effect> {
        val effects = mutableListOf<Effect>()
        if (clip.speed != 1f) effects += SpeedChangeEffect(clip.speed)
        val crop = clip.crop
        if (!crop.isNone) {
            effects += Crop(-1f + 2f * crop.left, 1f - 2f * crop.right, -1f + 2f * crop.bottom, 1f - 2f * crop.top)
        }
        if (clip.quarterTurns != 0 || clip.flipH || clip.flipV) {
            effects += ScaleAndRotateTransformation.Builder()
                // The editor turns clockwise. Media3 rotates counterclockwise.
                .setRotationDegrees(-DEGREES_PER_TURN * clip.quarterTurns)
                .setScale(if (clip.flipH) -1f else 1f, if (clip.flipV) -1f else 1f)
                .build()
        }
        FilterMatrices.forPreset(clip.filter)?.let { matrix -> effects += RgbMatrix { _, _ -> matrix } }
        val adjust = clip.adjustments
        if (adjust.brightness != 0f) effects += Brightness(adjust.brightness)
        if (adjust.contrast != 0f) effects += Contrast(adjust.contrast)
        if (adjust.saturation != 0f) {
            effects += HslAdjustment.Builder().adjustSaturation(adjust.saturation * PERCENT).build()
        }
        if (backdrop) effects += GaussianBlur(BACKDROP_BLUR_SIGMA)
        return effects
    }
}

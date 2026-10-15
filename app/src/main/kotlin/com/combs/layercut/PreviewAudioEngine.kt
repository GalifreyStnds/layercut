package com.combs.layercut

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipMath
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Project
import kotlin.math.abs

/**
 * Plays the project's sound during preview, one small player per clip, slaved to the picture clock.
 *
 * The picture preview carries no sound. Media3's composition player drops audio at some cut points,
 * and a player per clip cannot: each clip owns its decoder, so a cut is just one voice ending and the
 * next starting. Export still renders sound through the exporter, so this only affects what you hear
 * while editing. Call from the main thread only.
 */
class PreviewAudioEngine(private val context: Context) {
    private class Voice(val player: ExoPlayer, val key: SourceKey)

    /** What a voice's position depends on. A change here means the voice must be rebuilt. */
    private data class SourceKey(val uri: String, val sourceInMs: Long, val speed: Float, val startMs: Long, val durationMs: Long)

    private val voices = HashMap<String, Voice>()
    private var clips: List<Clip> = emptyList()
    private var lastPositionMs = 0L

    /** Replaces the clips that can make sound. Live settings apply on the next [tick]. */
    fun setProject(project: Project) {
        clips = project.tracks.flatMap { it.clips }.filter(::makesSound)
        val ids = clips.map { it.id }.toSet()
        voices.keys.filter { it !in ids }.forEach(::dropVoice)
        for (clip in clips) {
            val voice = voices[clip.id] ?: continue
            if (voice.key != keyOf(clip)) dropVoice(clip.id)
        }
        tick(lastPositionMs, playing = false)
    }

    /**
     * Moves every voice to where the timeline is. Call about 30 times a second while playing and once
     * after any seek or pause. [playing] must be false while the picture is stalled.
     */
    fun tick(positionMs: Long, playing: Boolean) {
        lastPositionMs = positionMs
        val wanted = HashSet<String>()
        for (clip in clips) {
            val inWindow = positionMs >= clip.timelineStartMs - PRELOAD_MS && positionMs < clip.timelineEndMs + LINGER_MS
            if (!inWindow) continue
            wanted += clip.id
            val voice = voices[clip.id] ?: createVoice(clip)?.also { voices[clip.id] = it } ?: continue
            drive(voice, clip, positionMs, playing)
        }
        voices.keys.filter { it !in wanted }.forEach(::dropVoice)
    }

    fun pauseAll() {
        voices.values.forEach { it.player.playWhenReady = false }
    }

    fun release() {
        voices.keys.toList().forEach(::dropVoice)
        clips = emptyList()
    }

    private fun drive(voice: Voice, clip: Clip, positionMs: Long, playing: Boolean) {
        val player = voice.player
        val inside = positionMs >= clip.timelineStartMs && positionMs < clip.timelineEndMs
        applyVolume(player, clip, positionMs)
        if (!(playing && inside)) {
            if (player.playWhenReady) player.playWhenReady = false
            // Pre-rolled voices wait at their first sample so they start without a seek.
            if (!inside && positionMs < clip.timelineStartMs && player.currentPosition != clip.sourceInMs) player.seekTo(clip.sourceInMs)
            return
        }
        val target = sourceTarget(clip, positionMs)
        val drift = abs(player.currentPosition - target)
        if (!player.playWhenReady || drift > DRIFT_MS) {
            player.seekTo(target)
            player.playWhenReady = true
        }
    }

    private fun sourceTarget(clip: Clip, positionMs: Long): Long =
        clip.sourceInMs + ((positionMs - clip.timelineStartMs) * clip.speed.toDouble()).toLong()

    private fun applyVolume(player: ExoPlayer, clip: Clip, positionMs: Long) {
        val volume = previewGain(clip, positionMs)
        if (abs(player.volume - volume) > VOLUME_EPSILON) player.volume = volume
    }

    private fun createVoice(clip: Clip): Voice? =
        try {
            val player = ExoPlayer.Builder(context)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
                .build()
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()
            player.setMediaItem(MediaItem.fromUri(Uri.parse(clip.uri)), clip.sourceInMs)
            player.playbackParameters = PlaybackParameters(clip.speed, 1f)
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.volume = 0f
            player.prepare()
            Voice(player, keyOf(clip))
        } catch (e: RuntimeException) {
            // A clip that cannot start leaves that clip silent in preview. The rest keep playing.
            AppLog.error("preview_voice_failed", e, fields = arrayOf("clip" to clip.id))
            null
        }

    private fun dropVoice(clipId: String) {
        voices.remove(clipId)?.player?.release()
    }

    private fun keyOf(clip: Clip) = SourceKey(clip.uri, clip.sourceInMs, clip.speed, clip.timelineStartMs, clip.durationMs)

    private fun makesSound(clip: Clip): Boolean =
        !clip.muted && (clip.type == ClipType.AUDIO || clip.type == ClipType.VIDEO)

    companion object {
        /** Voices start preparing this long before their clip so the first sound has no gap. */
        private const val PRELOAD_MS = 2_000L
        private const val LINGER_MS = 300L
        private const val DRIFT_MS = 120L
        private const val VOLUME_EPSILON = 0.01f

        /** ExoPlayer cannot boost above 1, so preview caps the shared gain there. */
        internal fun previewGain(clip: Clip, positionMs: Long): Float = ClipMath.audioGain(clip, positionMs).coerceIn(0f, 1f)
    }
}

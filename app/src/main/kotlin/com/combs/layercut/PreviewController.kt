package com.combs.layercut

import android.content.Context
import android.view.SurfaceView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.transformer.Composition

/**
 * Wraps [CompositionPlayer]. Must be used from the main thread only.
 *
 * The player is rebuilt for every new edit instead of being updated in place. That is simple and
 * reliable. The caller debounces edits so a drag does not rebuild on every frame.
 */
@UnstableApi
class PreviewController(
    private val context: Context,
    private val onError: () -> Unit,
) {
    private var player: CompositionPlayer? = null
    private var surfaceView: SurfaceView? = null
    private var durationMs: Long = 0L

    val positionMs: Long get() = player?.currentPosition ?: 0L

    val isPlaying: Boolean get() = player?.isPlaying == true

    fun attach(view: SurfaceView) {
        surfaceView = view
        player?.setVideoSurfaceView(view)
    }

    /** Replaces the player with one playing [composition], parked at [startMs]. A null composition just clears it. */
    fun load(composition: Composition?, projectDurationMs: Long, startMs: Long, playWhenReady: Boolean) {
        release()
        durationMs = projectDurationMs
        if (composition == null) return
        val next = CompositionPlayer.Builder(context)
            .setVideoGraphFactory(CompositorVideoGraphFactory(composition.videoCompositorSettings))
            .build()
        next.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                AppLog.error("preview_error", error, fields = arrayOf("code" to error.errorCodeName))
                onError()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                AppLog.info("preview_state", fields = arrayOf("state" to playbackState))
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                AppLog.info("preview_playing", fields = arrayOf("playing" to isPlaying, "volume" to next.volume))
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AppLog.info("preview_audio_session", fields = arrayOf("id" to audioSessionId))
            }
        })
        AppLog.info(
            "preview_load",
            fields = arrayOf(
                "sequences" to composition.sequences.size,
                "items" to composition.sequences.joinToString("|") { it.editedMediaItems.size.toString() },
                "durationMs" to projectDurationMs,
            ),
        )
        surfaceView?.let(next::setVideoSurfaceView)
        next.setComposition(composition)
        next.prepare()
        next.seekTo(startMs.coerceIn(0L, durationMs))
        next.playWhenReady = playWhenReady
        player = next
    }

    fun play() {
        val current = player ?: return
        if (current.currentPosition >= durationMs) current.seekTo(0L)
        current.play()
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceIn(0L, durationMs))
    }

    fun release() {
        player?.release()
        player = null
    }
}

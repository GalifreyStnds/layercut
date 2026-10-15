package com.combs.layercut

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.transformer.Composition
import com.combs.layercut.core.Layer
import com.combs.layercut.core.Watermark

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
    private val onReady: () -> Unit,
) {
    private var player: CompositionPlayer? = null
    private var surfaceView: SurfaceView? = null
    private var durationMs: Long = 0L
    private var compositor: LayerCompositor? = null
    private val handler = Handler(Looper.getMainLooper())
    private val endScrubbing = Runnable { player?.setScrubbingModeEnabled(false) }
    private var redrawScheduled = false
    private val redraw = Runnable {
        redrawScheduled = false
        val current = player ?: return@Runnable
        when {
            current.isPlaying -> Unit
            current.playbackState == Player.STATE_READY -> current.seekTo(current.currentPosition)
            // Still loading or seeking. Try again shortly instead of piling seeks on top of each other.
            current.playbackState == Player.STATE_BUFFERING -> scheduleRedraw()
        }
    }

    /** True once a composition is loaded and edits can be applied live. */
    val isLoaded: Boolean get() = player != null

    val positionMs: Long get() = player?.currentPosition ?: 0L

    val isPlaying: Boolean get() = player?.isPlaying == true

    fun attach(view: SurfaceView) {
        surfaceView = view
        player?.setVideoSurfaceView(view)
    }

    /** Replaces the player with one playing [composition], parked at [startMs]. A null composition just clears it. */
    fun load(composition: Composition?, projectDurationMs: Long, startMs: Long, playWhenReady: Boolean) {
        val started = android.os.SystemClock.elapsedRealtime()
        release()
        val releasedAt = android.os.SystemClock.elapsedRealtime()
        durationMs = projectDurationMs
        compositor = composition?.videoCompositorSettings as? LayerCompositor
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
                if (playbackState == Player.STATE_READY) onReady()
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
        AppLog.info(
            "preview_built",
            fields = arrayOf(
                "releaseMs" to (releasedAt - started),
                "createMs" to (android.os.SystemClock.elapsedRealtime() - releasedAt),
            ),
        )
    }

    fun play() {
        val current = player ?: return
        if (current.currentPosition >= durationMs) current.seekTo(0L)
        current.play()
    }

    fun pause() {
        player?.pause()
    }

    /**
     * Seeks, and keeps the player in scrubbing mode while seeks keep arriving. Scrubbing mode trades
     * power for fast frames, so it switches off shortly after the last seek.
     */
    fun seekTo(ms: Long) {
        val current = player ?: return
        current.setScrubbingModeEnabled(true)
        current.seekTo(ms.coerceIn(0L, durationMs))
        handler.removeCallbacks(endScrubbing)
        handler.postDelayed(endScrubbing, SCRUBBING_IDLE_MS)
    }

    /**
     * Applies new positions, sizes, and animations without rebuilding the player. A paused player
     * re-renders its current frame by seeking to where it already is.
     */
    fun updatePlacement(layers: List<Layer>, watermark: Watermark) {
        val current = player ?: return
        compositor?.update(layers, watermark)
        if (!current.isPlaying) scheduleRedraw()
    }

    /** A slider drag fires dozens of updates a second. Re-render at most a few times a second instead. */
    private fun scheduleRedraw() {
        if (redrawScheduled) return
        redrawScheduled = true
        handler.postDelayed(redraw, REDRAW_INTERVAL_MS)
    }

    fun release() {
        handler.removeCallbacks(endScrubbing)
        handler.removeCallbacks(redraw)
        redrawScheduled = false
        player?.release()
        player = null
    }

    private companion object {
        const val SCRUBBING_IDLE_MS = 300L
        const val REDRAW_INTERVAL_MS = 120L
    }
}

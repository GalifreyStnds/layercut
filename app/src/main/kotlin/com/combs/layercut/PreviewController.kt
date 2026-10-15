package com.combs.layercut

import android.content.Context
import android.view.SurfaceView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import com.combs.layercut.core.Project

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

    /** Replaces the player with one built from [project], parked at [startMs]. */
    fun load(project: Project, startMs: Long, playWhenReady: Boolean) {
        release()
        durationMs = project.durationMs
        val composition = CompositionFactory.build(project) ?: return
        val next = CompositionPlayer.Builder(context).build()
        next.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                AppLog.error("preview_error", error, fields = arrayOf("code" to error.errorCodeName))
                onError()
            }
        })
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

package com.combs.layercut

import android.content.Context
import androidx.media3.common.ColorInfo
import androidx.media3.common.DebugViewProvider
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.VideoGraph
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MultipleInputVideoGraph
import java.util.concurrent.Executor

/**
 * Lets the preview player use the same layer compositor as the exporter.
 *
 * CompositionPlayer builds a single-input graph and resets compositor settings to the default, so
 * layers would stack unscaled and the canvas size would be ignored. This factory builds a
 * multi-input graph and pins the compositor, whatever the player tries to set.
 */
@UnstableApi
class CompositorVideoGraphFactory(private val compositor: VideoCompositorSettings) : VideoGraph.Factory {
    private val inner = MultipleInputVideoGraph.Factory()

    override fun create(
        context: Context,
        outputColorInfo: ColorInfo,
        debugViewProvider: DebugViewProvider,
        listener: VideoGraph.Listener,
        listenerExecutor: Executor,
        initialTimestampOffsetUs: Long,
        renderFramesAutomatically: Boolean,
    ): VideoGraph {
        val graph = inner.create(
            context, outputColorInfo, debugViewProvider, listener, listenerExecutor,
            initialTimestampOffsetUs, renderFramesAutomatically,
        )
        return PinnedCompositorGraph(graph, compositor)
    }

    override fun supportsMultipleInputs(): Boolean = true

    private class PinnedCompositorGraph(
        private val graph: VideoGraph,
        private val compositor: VideoCompositorSettings,
    ) : VideoGraph by graph {
        override fun setCompositorSettings(videoCompositorSettings: VideoCompositorSettings) {
            graph.setCompositorSettings(compositor)
        }
    }
}

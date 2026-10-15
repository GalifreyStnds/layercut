package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PreviewKeyTest {
    private fun project(): Project {
        val clip = Clip("a", "file:///a.mp4", ClipType.VIDEO, 0, 0, 4_000, 4_000, widthPx = 1920, heightPx = 1080)
        return Timeline.addClip(Project.empty(), "v0", clip)
    }

    private fun Project.editClip(change: (Clip) -> Clip): Project =
        copy(tracks = tracks.map { t -> t.copy(clips = t.clips.map(change)) })

    @Test
    fun placementEditsDoNotChangeTheKey() {
        val base = project()
        val moved = base.editClip { it.copy(transform = Transform(x = 0.5f, scale = 2f, rotationDeg = 30f, opacity = 0.4f)) }
        assertEquals(base.previewKey(), moved.previewKey())
    }

    @Test
    fun keyframesAndAnimationsDoNotChangeTheKey() {
        val base = project()
        val animated = base.editClip {
            it.copy(
                keyframes = listOf(Keyframe(0, Transform()), Keyframe(1_000, Transform(x = 1f))),
                animIn = ClipAnimation(AnimationType.ZOOM, 300),
                animOut = ClipAnimation(AnimationType.FADE, 300),
            )
        }
        assertEquals(base.previewKey(), animated.previewKey())
    }

    @Test
    fun savingMetadataDoesNotChangeTheKey() {
        val base = project()
        assertEquals(base.previewKey(), base.copy(name = "Other", updatedAtMs = 99L).previewKey())
    }

    @Test
    fun mediaAffectingEditsChangeTheKey() {
        val base = project()
        val edits = listOf<(Clip) -> Clip>(
            { it.copy(volume = 0.5f) },
            { it.copy(fadeInMs = 200) },
            { it.copy(muted = true) },
            { it.copy(filter = FilterPreset.SEPIA) },
            { it.copy(adjustments = Adjustments(brightness = 0.2f)) },
            { it.copy(crop = CropRect(left = 0.1f)) },
            { it.copy(quarterTurns = 1) },
            { it.copy(flipH = true) },
            { it.copy(timelineStartMs = 500) },
            { it.copy(durationMs = 3_000) },
        )
        edits.forEach { edit -> assertNotEquals(base.previewKey(), base.editClip(edit).previewKey()) }
    }

    @Test
    fun canvasChangeChangesTheKey() {
        val base = project()
        assertNotEquals(base.previewKey(), base.copy(canvas = CanvasAspect.LANDSCAPE_16_9).previewKey())
    }

    @Test
    fun previewLayersSkipBackdrops() {
        val blurred = Clip("a", "file:///a.mp4", ClipType.VIDEO, 0, 0, 4_000, 4_000, widthPx = 1920, heightPx = 1080, blurBackground = true)
        val p = Timeline.addClip(Project.empty(), "v0", blurred)
        assertTrue(Layers.from(p).any { it.role == LayerRole.BACKDROP })
        assertTrue(Layers.from(p, includeBackdrops = false).none { it.role == LayerRole.BACKDROP })
    }
}

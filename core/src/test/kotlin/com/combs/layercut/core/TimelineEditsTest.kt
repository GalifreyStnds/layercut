package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TimelineEditsTest {
    private fun video(id: String, length: Long = 10_000, duration: Long = length, speed: Float = 1f) =
        Clip(id, "content://$id", ClipType.VIDEO, 0, 0, duration, length, speed = speed, widthPx = 1920, heightPx = 1080)

    private fun image(id: String, duration: Long = 3_000) =
        Clip(id, "content://$id", ClipType.IMAGE, 0, 0, duration, null)

    private fun text(id: String, duration: Long = 2_000) =
        Clip(id, "", ClipType.TEXT, 0, 0, duration, null, text = TextSpec("Hello"))

    private fun ids(): () -> String {
        var n = 0
        return { "gen${n++}" }
    }

    private fun clipsOn(project: Project, trackId: String) = project.tracks.first { it.id == trackId }.clips

    private fun clip(project: Project, id: String) = project.findClip(id)!!.second

    // Text

    @Test
    fun textClipsLiveOnVisualTracksOnly() {
        val p = Timeline.addClip(Project.empty(), "v1", text("t"))
        assertEquals(ClipType.TEXT, clip(p, "t").type)
        assertFailsWith<TimelineException> { Timeline.addClip(Project.empty(), "a0", text("t")) }
    }

    @Test
    fun textClipsRequireTextAndOthersForbidIt() {
        assertFailsWith<IllegalArgumentException> { Clip("t", "", ClipType.TEXT, 0, 0, 1000, null) }
        assertFailsWith<IllegalArgumentException> {
            Clip("i", "x", ClipType.IMAGE, 0, 0, 1000, null, text = TextSpec("no"))
        }
    }

    // Speed

    @Test
    fun speedUpShortensClipAndKeepsSourceSpan() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000))
        p = Timeline.setSpeed(p, "a", 2f)
        val c = clip(p, "a")
        assertEquals(5_000L, c.durationMs)
        assertEquals(10_000L, c.sourceSpanMs)
    }

    @Test
    fun slowDownLengthensClipButNotPastNeighbour() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.addClip(p, "v0", image("b"))
        assertFailsWith<TimelineException> { Timeline.setSpeed(p, "a", 0.5f) }
        assertEquals(4_000L, clip(p, "a").durationMs)
    }

    @Test
    fun speedRejectsImagesAndOutOfRangeValues() {
        val p = Timeline.addClip(Timeline.addClip(Project.empty(), "v0", image("i")), "v1", video("a"))
        assertFailsWith<TimelineException> { Timeline.setSpeed(p, "i", 2f) }
        assertFailsWith<TimelineException> { Timeline.setSpeed(p, "a", 0.05f) }
        assertFailsWith<TimelineException> { Timeline.setSpeed(p, "a", 11f) }
    }

    @Test
    fun speedStretchesKeyframes() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000))
        p = Timeline.upsertKeyframe(p, "a", 0, Transform())
        p = Timeline.upsertKeyframe(p, "a", 10_000, Transform(scale = 2f))
        p = Timeline.setSpeed(p, "a", 2f)
        assertEquals(listOf(0L, 5_000L), clip(p, "a").keyframes.map { it.timeMs })
    }

    @Test
    fun splitOfSpedUpClipKeepsSourceContinuous() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000, duration = 5_000, speed = 2f))
        p = Timeline.splitClip(p, "a", 2_000, ids())
        val left = clip(p, "a")
        val right = clip(p, "gen0")
        assertEquals(2_000L, left.durationMs)
        assertEquals(4_000L, right.sourceInMs)
        assertEquals(3_000L, right.durationMs)
        assertEquals(10_000L, right.sourceOutMs)
    }

    @Test
    fun trimStartOfSpedUpClipAdvancesSourceByScaledAmount() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000, duration = 5_000, speed = 2f))
        p = Timeline.trimStart(p, "a", 1_000)
        assertEquals(2_000L, clip(p, "a").sourceInMs)
        assertEquals(4_000L, clip(p, "a").durationMs)
    }

    // Keyframes

    @Test
    fun splitDividesKeyframesWithBoundaryOnEachSide() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.upsertKeyframe(p, "a", 0, Transform(scale = 1f))
        p = Timeline.upsertKeyframe(p, "a", 4_000, Transform(scale = 2f))
        p = Timeline.splitClip(p, "a", 1_000, ids())
        val left = clip(p, "a").keyframes
        val right = clip(p, "gen0").keyframes
        assertEquals(listOf(0L, 1_000L), left.map { it.timeMs })
        assertEquals(1.25f, left.last().transform.scale, 1e-4f)
        assertEquals(listOf(0L, 3_000L), right.map { it.timeMs })
        assertEquals(1.25f, right.first().transform.scale, 1e-4f)
        assertEquals(2f, right.last().transform.scale, 1e-4f)
    }

    @Test
    fun trimStartKeepsKeyframesAligned() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.upsertKeyframe(p, "a", 0, Transform(scale = 1f))
        p = Timeline.upsertKeyframe(p, "a", 4_000, Transform(scale = 2f))
        p = Timeline.trimStart(p, "a", 2_000)
        val frames = clip(p, "a").keyframes
        assertEquals(listOf(0L, 2_000L), frames.map { it.timeMs })
        assertEquals(1.5f, frames.first().transform.scale, 1e-4f)
    }

    @Test
    fun trimEndDropsLateKeyframesAndAddsBoundary() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.upsertKeyframe(p, "a", 0, Transform(scale = 1f))
        p = Timeline.upsertKeyframe(p, "a", 4_000, Transform(scale = 2f))
        p = Timeline.trimEnd(p, "a", 2_000)
        val frames = clip(p, "a").keyframes
        assertEquals(listOf(0L, 2_000L), frames.map { it.timeMs })
        assertEquals(1.5f, frames.last().transform.scale, 1e-4f)
    }

    @Test
    fun upsertReplacesKeyframeAtSameTimeAndRejectsOutside() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.upsertKeyframe(p, "a", 1_000, Transform(scale = 1f))
        p = Timeline.upsertKeyframe(p, "a", 1_000, Transform(scale = 3f))
        assertEquals(1, clip(p, "a").keyframes.size)
        assertEquals(3f, clip(p, "a").keyframes.single().transform.scale)
        assertFailsWith<TimelineException> { Timeline.upsertKeyframe(p, "a", 4_001, Transform()) }
    }

    @Test
    fun removeKeyframeFailsWhenMissing() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a"))
        assertFailsWith<TimelineException> { Timeline.removeKeyframe(p, "a", 500) }
    }

    @Test
    fun applyTransformSetsBaseWithoutKeyframesAndRecordsWithThem() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.applyTransformAt(p, "a", 1_000, Transform(x = 0.5f))
        assertEquals(0.5f, clip(p, "a").transform.x)
        assertTrue(clip(p, "a").keyframes.isEmpty())
        p = Timeline.upsertKeyframe(p, "a", 0, Transform())
        p = Timeline.applyTransformAt(p, "a", 2_000, Transform(x = -0.5f))
        assertEquals(listOf(0L, 2_000L), clip(p, "a").keyframes.map { it.timeMs })
    }

    // Freeze frame

    @Test
    fun freezeFrameSplitsInsertsStillAndRipplesLaterClips() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000))
        p = Timeline.addClip(p, "v0", image("later", 2_000))
        p = Timeline.insertFreezeFrame(p, "a", 4_000, 2_000, "file://still", ids())
        val clips = clipsOn(p, "v0")
        assertEquals(4, clips.size)
        assertEquals(0L to 4_000L, clips[0].timelineStartMs to clips[0].timelineEndMs)
        assertEquals(ClipType.IMAGE, clips[1].type)
        assertEquals(4_000L to 6_000L, clips[1].timelineStartMs to clips[1].timelineEndMs)
        assertEquals(6_000L to 12_000L, clips[2].timelineStartMs to clips[2].timelineEndMs)
        assertEquals(4_000L, clips[2].sourceInMs)
        assertEquals("later", clips[3].id)
        assertEquals(12_000L to 14_000L, clips[3].timelineStartMs to clips[3].timelineEndMs)
    }

    @Test
    fun freezeFrameRejectsNonVideoAndEdgePoints() {
        val p = Timeline.addClip(Timeline.addClip(Project.empty(), "v0", video("a")), "v1", image("i"))
        assertFailsWith<TimelineException> { Timeline.insertFreezeFrame(p, "i", 1_000, 1_000, "u", ids()) }
        assertFailsWith<TimelineException> { Timeline.insertFreezeFrame(p, "a", 0, 1_000, "u", ids()) }
        assertFailsWith<TimelineException> { Timeline.insertFreezeFrame(p, "a", 5_000, 10, "u", ids()) }
    }

    // Detach audio

    @Test
    fun detachAudioCreatesAudioClipAndMutesVideo() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000), atMs = 1_000)
        p = Timeline.detachAudio(p, "a", ids())
        val audio = clipsOn(p, "a0").single()
        assertEquals(ClipType.AUDIO, audio.type)
        assertEquals(1_000L, audio.timelineStartMs)
        assertEquals(5_000L, audio.durationMs)
        assertEquals("content://a", audio.uri)
        assertTrue(clip(p, "a").muted)
    }

    @Test
    fun detachAudioFailsWhenAlreadyMutedOrSlotTaken() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        val detached = Timeline.detachAudio(p, "a", ids())
        assertFailsWith<TimelineException> { Timeline.detachAudio(detached, "a", ids()) }
        for (track in listOf("a0", "a1", "a2")) {
            p = Timeline.addClip(p, track, Clip("m$track", "content://m", ClipType.AUDIO, 0, 0, 9_000, 9_000))
        }
        assertFailsWith<TimelineException> { Timeline.detachAudio(p, "a", ids()) }
        assertEquals(false, clip(p, "a").muted)
    }

    @Test
    fun detachAudioUsesNextFreeAudioLayer() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        p = Timeline.addClip(p, "a0", Clip("m", "content://m", ClipType.AUDIO, 0, 0, 9_000, 9_000))
        val detached = Timeline.detachAudio(p, "a", ids())
        assertEquals(1, clipsOn(detached, "a1").size)
    }

    @Test
    fun detachAudioFailsForImages() {
        val p = Timeline.addClip(Project.empty(), "v0", image("i"))
        assertFailsWith<TimelineException> { Timeline.detachAudio(p, "i", ids()) }
    }

    // Duplicate and free start

    @Test
    fun duplicateLandsAfterOriginalAndSkipsNeighbours() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        p = Timeline.addClip(p, "v0", image("b", 2_000), atMs = 2_500)
        p = Timeline.duplicateClip(p, "a", ids())
        val copy = clip(p, "gen0")
        assertEquals(4_500L, copy.timelineStartMs)
        assertEquals(2_000L, copy.durationMs)
    }

    @Test
    fun findFreeStartReturnsDesiredWhenFreeAndPushesPastClashes() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        p = Timeline.addClip(p, "v0", image("b", 1_000), atMs = 3_000)
        val track = p.tracks.first { it.id == "v0" }
        assertEquals(2_000L, Timeline.findFreeStart(track, 2_000, 1_000))
        assertEquals(4_000L, Timeline.findFreeStart(track, 2_500, 1_500))
        assertEquals(0L, Timeline.findFreeStart(track, 0, 2_000, ignoreId = "a"))
    }

    // Update

    @Test
    fun updateClipRejectsInvalidValuesAsTimelineErrors() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a"))
        assertFailsWith<TimelineException> { Timeline.updateClip(p, "a") { it.copy(volume = 9f) } }
        assertFailsWith<TimelineException> { Timeline.updateClip(p, "a") { it.copy(quarterTurns = 4) } }
        assertFailsWith<TimelineException> { Timeline.updateClip(p, "nope") { it } }
    }

    @Test
    fun updateClipAppliesLookChanges() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a"))
        p = Timeline.updateClip(p, "a") {
            it.copy(filter = FilterPreset.SEPIA, crop = CropRect(left = 0.1f), flipH = true, quarterTurns = 1)
        }
        val c = clip(p, "a")
        assertEquals(FilterPreset.SEPIA, c.filter)
        assertEquals(0.1f, c.crop.left)
        assertTrue(c.flipH)
        assertEquals(1, c.quarterTurns)
    }

    @Test
    fun splitMovesAnimationsToTheOuterHalves() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 6_000))
        p = Timeline.updateClip(p, "a") {
            it.copy(animIn = ClipAnimation(AnimationType.FADE), animOut = ClipAnimation(AnimationType.ZOOM))
        }
        p = Timeline.splitClip(p, "a", 3_000, ids())
        assertEquals(AnimationType.FADE, clip(p, "a").animIn.type)
        assertEquals(AnimationType.NONE, clip(p, "a").animOut.type)
        assertEquals(AnimationType.NONE, clip(p, "gen0").animIn.type)
        assertEquals(AnimationType.ZOOM, clip(p, "gen0").animOut.type)
    }

    @Test
    fun moveAcrossVisualTracksKeepsOtherTracksIntact() {
        var p = Timeline.addClip(Project.empty(), "v0", text("t"))
        p = Timeline.moveClip(p, "t", 500, toTrackId = "v2")
        assertTrue(clipsOn(p, "v0").isEmpty())
        assertEquals(500L, clipsOn(p, "v2").single().timelineStartMs)
    }

    @Test
    fun editsPreserveProjectSettings() {
        val base = Project.empty().copy(canvas = CanvasAspect.SQUARE, name = "Keep")
        val p = Timeline.addClip(base, "v0", image("a"))
        assertEquals(CanvasAspect.SQUARE, p.canvas)
        assertEquals("Keep", p.name)
    }
}

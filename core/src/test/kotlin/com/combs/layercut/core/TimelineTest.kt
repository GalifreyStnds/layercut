package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelineTest {
    private fun video(id: String, length: Long = 10_000, inMs: Long = 0, duration: Long = length - inMs) =
        Clip(id, "content://$id", ClipType.VIDEO, 0, inMs, duration, length)

    private fun image(id: String, duration: Long = 3_000) =
        Clip(id, "content://$id", ClipType.IMAGE, 0, 0, duration, null)

    private fun audio(id: String, length: Long = 20_000) =
        Clip(id, "content://$id", ClipType.AUDIO, 0, 0, length, length)

    private fun ids(): () -> String {
        var n = 0
        return { "gen${n++}" }
    }

    private fun clipsOn(project: Project, trackId: String) =
        project.tracks.first { it.id == trackId }.clips

    // Empty project

    @Test
    fun emptyProjectHasThreeVisualTracksAndThreeAudioTracks() {
        val project = Project.empty()
        assertEquals(listOf("v0", "v1", "v2", "a0", "a1", "a2"), project.tracks.map { it.id })
        assertEquals(3, project.tracks.count { it.kind == TrackKind.VISUAL })
        assertEquals(3, project.tracks.count { it.kind == TrackKind.AUDIO })
        assertEquals(0L, project.durationMs)
    }

    // Add

    @Test
    fun addAppendsToEndOfTrack() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a", length = 4_000))
        p = Timeline.addClip(p, "v0", image("b", 2_000))
        val clips = clipsOn(p, "v0")
        assertEquals(listOf(0L, 4_000L), clips.map { it.timelineStartMs })
        assertEquals(6_000L, p.durationMs)
    }

    @Test
    fun addAtPositionPlacesClipThere() {
        val p = Timeline.addClip(Project.empty(), "v1", image("a", 1_000), atMs = 2_500)
        assertEquals(2_500L, clipsOn(p, "v1").single().timelineStartMs)
    }

    @Test
    fun addRejectsOverlap() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        assertFailsWith<TimelineException> { Timeline.addClip(p, "v0", image("b"), atMs = 4_999) }
    }

    @Test
    fun addAllowsTouchingClips() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        val after = Timeline.addClip(p, "v0", image("b"), atMs = 5_000)
        assertEquals(2, clipsOn(after, "v0").size)
    }

    @Test
    fun addRejectsWrongTrackKind() {
        assertFailsWith<TimelineException> { Timeline.addClip(Project.empty(), "a0", video("a")) }
        assertFailsWith<TimelineException> { Timeline.addClip(Project.empty(), "v0", audio("a")) }
    }

    @Test
    fun addRejectsUnknownTrackAndNegativeStart() {
        assertFailsWith<TimelineException> { Timeline.addClip(Project.empty(), "nope", video("a")) }
        assertFailsWith<TimelineException> { Timeline.addClip(Project.empty(), "v0", video("a"), atMs = -1) }
    }

    @Test
    fun addRejectsClipShorterThanMinimum() {
        assertFailsWith<TimelineException> {
            Timeline.addClip(Project.empty(), "v0", image("a", Timeline.MIN_CLIP_MS - 1))
        }
    }

    @Test
    fun overlayTracksDoNotConflictWithEachOther() {
        var p = Timeline.addClip(Project.empty(), "v0", video("a"))
        p = Timeline.addClip(p, "v1", image("b"), atMs = 2_000)
        assertEquals(1, clipsOn(p, "v0").size)
        assertEquals(1, clipsOn(p, "v1").size)
    }

    // Remove

    @Test
    fun removeDeletesOnlyThatClip() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a"))
        p = Timeline.addClip(p, "v0", image("b"))
        p = Timeline.removeClip(p, "a")
        assertEquals(listOf("b"), clipsOn(p, "v0").map { it.id })
    }

    @Test
    fun removeUnknownClipFails() {
        assertFailsWith<TimelineException> { Timeline.removeClip(Project.empty(), "ghost") }
    }

    // Split

    @Test
    fun splitKeepsSourceContinuousForVideo() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000), atMs = 1_000)
        val s = Timeline.splitClip(p, "a", atMs = 4_000, newId = ids())
        val (left, right) = clipsOn(s, "v0")
        assertEquals("a", left.id)
        assertEquals(1_000L, left.timelineStartMs)
        assertEquals(3_000L, left.durationMs)
        assertEquals(0L, left.sourceInMs)
        assertEquals("gen0", right.id)
        assertEquals(4_000L, right.timelineStartMs)
        assertEquals(7_000L, right.durationMs)
        assertEquals(3_000L, right.sourceInMs)
        assertEquals(left.sourceOutMs, right.sourceInMs)
        assertEquals(p.durationMs, s.durationMs)
    }

    @Test
    fun splitImageKeepsSourceOffsetAtZero() {
        val p = Timeline.addClip(Project.empty(), "v0", image("a", 4_000))
        val s = Timeline.splitClip(p, "a", atMs = 1_500, newId = ids())
        val (left, right) = clipsOn(s, "v0")
        assertEquals(1_500L, left.durationMs)
        assertEquals(2_500L, right.durationMs)
        assertEquals(0L, right.sourceInMs)
        assertNull(right.sourceLengthMs)
    }

    @Test
    fun splitRejectsPointsTooCloseToEdges() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        assertFailsWith<TimelineException> { Timeline.splitClip(p, "a", 0, ids()) }
        assertFailsWith<TimelineException> { Timeline.splitClip(p, "a", Timeline.MIN_CLIP_MS - 1, ids()) }
        assertFailsWith<TimelineException> { Timeline.splitClip(p, "a", 5_000, ids()) }
        assertFailsWith<TimelineException> { Timeline.splitClip(p, "a", 5_000 - Timeline.MIN_CLIP_MS + 1, ids()) }
        assertFailsWith<TimelineException> { Timeline.splitClip(p, "a", 9_000, ids()) }
    }

    @Test
    fun splitAcceptsExactMinimumOnBothSides() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        Timeline.splitClip(p, "a", Timeline.MIN_CLIP_MS, ids())
        Timeline.splitClip(p, "a", 5_000 - Timeline.MIN_CLIP_MS, ids())
    }

    // Trim start

    @Test
    fun trimStartAdvancesSourceAndKeepsRightEdge() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000), atMs = 2_000)
        val t = Timeline.trimStart(p, "a", 5_000)
        val clip = clipsOn(t, "v0").single()
        assertEquals(5_000L, clip.timelineStartMs)
        assertEquals(3_000L, clip.sourceInMs)
        assertEquals(7_000L, clip.durationMs)
        assertEquals(12_000L, clip.timelineEndMs)
    }

    @Test
    fun trimStartCanRestoreTrimmedHead() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000), atMs = 2_000)
        val trimmed = Timeline.trimStart(p, "a", 5_000)
        val restored = Timeline.trimStart(trimmed, "a", 2_000)
        assertEquals(clipsOn(p, "v0"), clipsOn(restored, "v0"))
    }

    @Test
    fun trimStartCannotExtendBeforeSourceStart() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000), atMs = 2_000)
        assertFailsWith<TimelineException> { Timeline.trimStart(p, "a", 1_000) }
    }

    @Test
    fun trimStartCannotMakeClipTooShort() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 5_000))
        assertFailsWith<TimelineException> { Timeline.trimStart(p, "a", 5_000 - Timeline.MIN_CLIP_MS + 1) }
        Timeline.trimStart(p, "a", 5_000 - Timeline.MIN_CLIP_MS)
    }

    @Test
    fun trimStartRejectsOverlapWithPreviousClip() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        p = Timeline.addClip(p, "v0", image("b", 2_000))
        assertFailsWith<TimelineException> { Timeline.trimStart(p, "b", 1_000) }
    }

    @Test
    fun trimStartOnImageIsFreeToExtendLeftIntoGap() {
        val p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000), atMs = 3_000)
        val t = Timeline.trimStart(p, "a", 1_000)
        val clip = clipsOn(t, "v0").single()
        assertEquals(1_000L, clip.timelineStartMs)
        assertEquals(4_000L, clip.durationMs)
        assertEquals(0L, clip.sourceInMs)
    }

    // Trim end

    @Test
    fun trimEndShortensClip() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000))
        val t = Timeline.trimEnd(p, "a", 6_000)
        assertEquals(6_000L, clipsOn(t, "v0").single().durationMs)
        assertEquals(6_000L, t.durationMs)
    }

    @Test
    fun trimEndCannotPassSourceEnd() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a", length = 10_000, duration = 4_000))
        Timeline.trimEnd(p, "a", 10_000)
        assertFailsWith<TimelineException> { Timeline.trimEnd(p, "a", 10_001) }
    }

    @Test
    fun trimEndOnImageCanExtendFreely() {
        val p = Timeline.addClip(Project.empty(), "v0", image("a", 1_000))
        val t = Timeline.trimEnd(p, "a", 60_000)
        assertEquals(60_000L, clipsOn(t, "v0").single().durationMs)
    }

    @Test
    fun trimEndRejectsTooShortAndOverlap() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        p = Timeline.addClip(p, "v0", image("b", 2_000))
        assertFailsWith<TimelineException> { Timeline.trimEnd(p, "a", Timeline.MIN_CLIP_MS - 1) }
        assertFailsWith<TimelineException> { Timeline.trimEnd(p, "a", 2_001) }
    }

    // Move

    @Test
    fun moveChangesStartOnSameTrack() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 1_000))
        p = Timeline.addClip(p, "v0", image("b", 1_000))
        p = Timeline.moveClip(p, "a", 5_000)
        assertEquals(listOf("b", "a"), clipsOn(p, "v0").map { it.id })
    }

    @Test
    fun moveToOtherTrackRemovesFromSource() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 1_000))
        p = Timeline.moveClip(p, "a", 500, toTrackId = "v2")
        assertTrue(clipsOn(p, "v0").isEmpty())
        assertEquals(500L, clipsOn(p, "v2").single().timelineStartMs)
    }

    @Test
    fun moveOntoItselfDoesNotCountAsOverlap() {
        val p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        val moved = Timeline.moveClip(p, "a", 1_000)
        assertEquals(1_000L, clipsOn(moved, "v0").single().timelineStartMs)
    }

    @Test
    fun moveRejectsOverlapWrongKindAndNegative() {
        var p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        p = Timeline.addClip(p, "v0", image("b", 2_000))
        assertFailsWith<TimelineException> { Timeline.moveClip(p, "b", 1_000) }
        assertFailsWith<TimelineException> { Timeline.moveClip(p, "b", 5_000, toTrackId = "a0") }
        assertFailsWith<TimelineException> { Timeline.moveClip(p, "b", -1) }
    }

    @Test
    fun failedEditLeavesProjectUntouched() {
        val p = Timeline.addClip(Project.empty(), "v0", image("a", 2_000))
        val before = p.copy()
        runCatching { Timeline.trimEnd(p, "a", 1) }
        assertEquals(before, p)
    }

    // Audio track

    @Test
    fun audioClipsLiveOnAudioTrackAndCountTowardDuration() {
        val p = Timeline.addClip(Project.empty(), "a0", audio("m", length = 30_000))
        assertEquals(30_000L, p.durationMs)
        val split = Timeline.splitClip(p, "m", 10_000, ids())
        assertEquals(2, clipsOn(split, "a0").size)
    }

    // Queries

    @Test
    fun clipsAtReturnsActiveClipsWithTrackIndexAndHonorsBoundaries() {
        var p = Timeline.addClip(Project.empty(), "v0", video("base", length = 10_000))
        p = Timeline.addClip(p, "v1", image("over", 2_000), atMs = 3_000)
        p = Timeline.addClip(p, "a0", audio("m"))

        assertEquals(listOf(0 to "base", 3 to "m"), Timeline.clipsAt(p, 2_999).map { it.first to it.second.id })
        assertEquals(listOf(0 to "base", 1 to "over", 3 to "m"), Timeline.clipsAt(p, 3_000).map { it.first to it.second.id })
        assertEquals(listOf(0 to "base", 3 to "m"), Timeline.clipsAt(p, 5_000).map { it.first to it.second.id })
        assertTrue(Timeline.clipsAt(p, 20_000).isEmpty())
    }

    // Model invariants

    @Test
    fun clipConstructorRejectsInvalidState() {
        assertFailsWith<IllegalArgumentException> { Clip("x", "u", ClipType.VIDEO, 0, 0, 0, 1_000) }
        assertFailsWith<IllegalArgumentException> { Clip("x", "u", ClipType.VIDEO, 0, 900, 200, 1_000) }
        assertFailsWith<IllegalArgumentException> { Clip("x", "u", ClipType.VIDEO, 0, 0, 100, null) }
        assertFailsWith<IllegalArgumentException> { Clip("x", "u", ClipType.IMAGE, 0, 0, 100, 500) }
        assertFailsWith<IllegalArgumentException> { Clip("x", "u", ClipType.IMAGE, -1, 0, 100, null) }
    }

    @Test
    fun oldProjectGainsMissingAudioTracksAndKeepsClips() {
        val old = Timeline.addClip(Project(listOf(Track("v0", TrackKind.VISUAL), Track("a0", TrackKind.AUDIO))), "a0", audio("m"))
        val upgraded = old.withStandardTracks()
        assertEquals(listOf("v0", "a0", "v1", "v2", "a1", "a2"), upgraded.tracks.map { it.id })
        assertEquals(1, clipsOn(upgraded, "a0").size)
        assertEquals(upgraded, upgraded.withStandardTracks())
    }
}

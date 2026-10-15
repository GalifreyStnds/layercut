package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TimelineRippleTest {
    private fun video(id: String, duration: Long = 2_000) =
        Clip(id, "content://$id", ClipType.VIDEO, 0, 0, duration, 10_000)

    /** v0: a [0,2000) gap [2000,3000) b [3000,5000) gap [5000,6000) c [6000,8000) */
    private fun project(): Project {
        var p = Project.empty()
        p = Timeline.addClip(p, "v0", video("a"), 0)
        p = Timeline.addClip(p, "v0", video("b"), 3_000)
        p = Timeline.addClip(p, "v0", video("c"), 6_000)
        return p
    }

    private fun starts(p: Project, track: String = "v0") =
        p.tracks.first { it.id == track }.clips.associate { it.id to it.timelineStartMs }

    @Test
    fun findsGapsBetweenClips() {
        val gaps = Ripple.gaps(project().tracks.first { it.id == "v0" })
        assertEquals(listOf(Gap("v0", 2_000, 3_000), Gap("v0", 5_000, 6_000)), gaps)
    }

    @Test
    fun leadingGapCounts() {
        val p = Timeline.addClip(Project.empty(), "v0", video("a"), 1_000)
        assertEquals(listOf(Gap("v0", 0, 1_000)), Ripple.gaps(p.tracks.first { it.id == "v0" }))
    }

    @Test
    fun emptyTrackHasNoGaps() {
        assertEquals(emptyList(), Ripple.gaps(Project.empty().tracks.first()))
    }

    @Test
    fun gapAtFindsOnlyInsideGap() {
        val track = project().tracks.first { it.id == "v0" }
        assertEquals(2_000L, Ripple.gapAt(track, 2_500)?.startMs)
        assertNull(Ripple.gapAt(track, 1_000))
        assertNull(Ripple.gapAt(track, 3_000))
    }

    @Test
    fun deleteGapPullsLaterClipsLeft() {
        val p = Ripple.deleteGap(project(), "v0", 2_000)
        assertEquals(mapOf("a" to 0L, "b" to 2_000L, "c" to 5_000L), starts(p))
    }

    @Test
    fun deleteGapRejectsUnknownGap() {
        assertFailsWith<TimelineException> { Ripple.deleteGap(project(), "v0", 1_234) }
        assertFailsWith<TimelineException> { Ripple.deleteGap(project(), "nope", 2_000) }
    }

    @Test
    fun closeAllGapsPacksClips() {
        val p = Ripple.closeAllGaps(project(), "v0")
        assertEquals(mapOf("a" to 0L, "b" to 2_000L, "c" to 4_000L), starts(p))
    }

    @Test
    fun closeAllGapsLeavesOtherTracksAlone() {
        val base = Timeline.addClip(project(), "v1", video("x"), 4_000)
        assertEquals(4_000L, starts(Ripple.closeAllGaps(base, "v0"), "v1")["x"])
    }

    @Test
    fun rippleDeletePullsLaterClipsLeft() {
        val p = Ripple.rippleDelete(project(), "b")
        assertEquals(mapOf("a" to 0L, "c" to 4_000L), starts(p))
    }

    @Test
    fun rippleDeleteKeepsGapBeforeClip() {
        val p = Ripple.rippleDelete(project(), "a")
        assertEquals(mapOf("b" to 1_000L, "c" to 4_000L), starts(p))
    }

    @Test
    fun rippleDeleteUnknownClipFails() {
        assertFailsWith<TimelineException> { Ripple.rippleDelete(project(), "zzz") }
    }

    @Test
    fun trimStartToPlayheadKeepsStartAndClosesHole() {
        val p = Ripple.trimStartToPlayhead(project(), "b", 3_500)
        val b = p.findClip("b")!!.second
        assertEquals(3_000L, b.timelineStartMs)
        assertEquals(1_500L, b.durationMs)
        assertEquals(500L, b.sourceInMs)
        assertEquals(5_500L, starts(p)["c"])
    }

    @Test
    fun trimStartToPlayheadOutsideClipFails() {
        assertFailsWith<TimelineException> { Ripple.trimStartToPlayhead(project(), "b", 3_000) }
        assertFailsWith<TimelineException> { Ripple.trimStartToPlayhead(project(), "b", 9_000) }
    }

    @Test
    fun trimEndToPlayheadPullsLaterClipsLeft() {
        val p = Ripple.trimEndToPlayhead(project(), "b", 4_000)
        assertEquals(1_000L, p.findClip("b")!!.second.durationMs)
        assertEquals(5_000L, starts(p)["c"])
    }

    @Test
    fun trimEndToPlayheadOutsideClipFails() {
        assertFailsWith<TimelineException> { Ripple.trimEndToPlayhead(project(), "b", 5_000) }
    }

    @Test
    fun snapPointsIncludeEdgesPlayheadAndZeroButNotExcluded() {
        val points = Ripple.snapPoints(project(), 4_200, excludeClipId = "b")
        assertEquals(listOf(0L, 2_000L, 4_200L, 6_000L, 8_000L), points)
    }

    @Test
    fun snapPicksNearestWithinThreshold() {
        val points = listOf(0L, 1_000L, 1_100L)
        assertEquals(1_000L, Ripple.snap(950, points, 100))
        assertEquals(1_100L, Ripple.snap(1_090, points, 100))
        assertNull(Ripple.snap(500, points, 100))
        assertNull(Ripple.snap(10, emptyList(), 100))
    }

    @Test
    fun snapSpanSnapsStartEdge() {
        assertEquals(2_000L to 2_000L, Ripple.snapSpan(1_950, 1_000, listOf(2_000L), 100))
    }

    @Test
    fun snapSpanSnapsEndEdge() {
        assertEquals(2_000L to 3_000L, Ripple.snapSpan(1_950, 1_000, listOf(3_000L), 100))
    }

    @Test
    fun snapSpanPrefersCloserEdge() {
        assertEquals(1_040L to 1_040L, Ripple.snapSpan(1_000, 1_000, listOf(1_040L, 2_090L), 100))
    }

    @Test
    fun snapSpanReturnsNullWhenFar() {
        assertNull(Ripple.snapSpan(5_000, 1_000, listOf(0L), 100))
    }
}

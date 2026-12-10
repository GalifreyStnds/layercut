package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackIdsTest {
    @Test
    fun namedTracksExistInEmptyProject() {
        val ids = Project.empty().tracks.map { it.id }
        assertTrue(Project.BASE_TRACK_ID in ids)
        assertTrue(Project.TEXT_TRACK_ID in ids)
    }

    @Test
    fun topLayerComesFirst() {
        val top = Project.empty().visualTracksTopFirst()
        assertEquals(Project.TEXT_TRACK_ID, top.first().id)
        assertEquals(Project.BASE_TRACK_ID, top.last().id)
    }
}

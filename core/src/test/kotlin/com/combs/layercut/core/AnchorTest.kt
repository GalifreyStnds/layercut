package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnchorTest {
    @Test
    fun onCanvasCentersPassThrough() {
        assertEquals(Anchor(0.5f, 0f), Anchor.of(0.5f, 1f))
        assertEquals(Anchor(-1f, 0f), Anchor.of(-1f, 0f))
    }

    @Test
    fun offCanvasCentersStayInMedia3Range() {
        // The drawn center is background - overlay * half.
        assertEquals(Anchor(1f, -0.5f), Anchor.of(1.5f, 1f))
        assertEquals(Anchor(-1f, 0.5f), Anchor.of(-1.5f, 1f))
    }

    @Test
    fun fullyOffCanvasIsNotDrawn() {
        assertNull(Anchor.of(2f, 0.5f))
        assertNull(Anchor.of(-2f, 1f))
        assertNull(Anchor.of(1.5f, 0f))
    }
}

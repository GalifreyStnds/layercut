package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TimecodeTest {
    @Test
    fun formatsZero() = assertEquals("0:00.0", formatTimecode(0))

    @Test
    fun formatsTenthsAndTruncatesRatherThanRounds() {
        assertEquals("0:01.2", formatTimecode(1_299))
        assertEquals("0:00.9", formatTimecode(999))
    }

    @Test
    fun formatsMinutes() = assertEquals("2:05.5", formatTimecode(125_500))

    @Test
    fun treatsNegativeAsZero() = assertEquals("0:00.0", formatTimecode(-5_000))
}

package com.hondadash.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputDisplayAreaTest {

    @Test
    fun encodeDecodeRoundTrip() {
        val area = OutputDisplayArea(12, 24, 36, 48)
        assertEquals(area, OutputDisplayArea.decode(area.encode()))
        assertEquals(OutputDisplayArea(), OutputDisplayArea.decode("bad"))
        assertEquals(OutputDisplayArea(), OutputDisplayArea.decode(null))
    }

    @Test
    fun boundedKeepsAtLeastMinimumArea() {
        val area = OutputDisplayArea(1000, 1000, 1000, 1000).bounded(480, 640)
        assertTrue(480 - area.left - area.right >= OutputDisplayArea.MIN_SIZE)
        assertTrue(640 - area.top - area.bottom >= OutputDisplayArea.MIN_SIZE)
        assertFalse(area.isEmpty())
    }

    @Test
    fun emptyIsEmpty() {
        assertTrue(OutputDisplayArea().isEmpty())
        assertFalse(OutputDisplayArea(0, 0, 8, 0).isEmpty())
    }
}

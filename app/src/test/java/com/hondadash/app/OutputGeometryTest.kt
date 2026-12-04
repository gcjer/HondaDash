package com.hondadash.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutputGeometryTest {

    @Test
    fun mapsFullCanvasWhenSourceAndCanvasMatch() {
        val point = OutputGeometry.mapTouch(
            0.5f, 0.5f, 100, 100, 100, 100,
            StreamProfile.Scale.FIT, OutputDisplayArea(),
        )
        assertEquals(50 to 50, point)
    }

    @Test
    fun marginsMoveTheContentRect() {
        val content = OutputGeometry.contentRect(
            100, 100, 100, 100, StreamProfile.Scale.FIT,
            OutputDisplayArea(10, 10, 10, 10),
        )!!
        assertEquals(10f, content.left, 0.01f)
        assertEquals(90f, content.right, 0.01f)
        assertEquals(50 to 50, OutputGeometry.mapTouch(
            0.5f, 0.5f, 100, 100, 100, 100,
            StreamProfile.Scale.FIT, OutputDisplayArea(10, 10, 10, 10),
        ))
        assertNull(
            OutputGeometry.mapTouch(
                0.01f, 0.01f, 100, 100, 100, 100,
                StreamProfile.Scale.FIT, OutputDisplayArea(10, 10, 10, 10),
            ),
        )
    }

    @Test
    fun fitLetterboxIsNotTouchable() {
        val point = OutputGeometry.mapTouch(
            0.5f, 0.1f, 100, 100, 200, 100,
            StreamProfile.Scale.FIT, OutputDisplayArea(),
        )
        assertNull(point)
        assertEquals(100 to 50, OutputGeometry.mapTouch(
            0.5f, 0.5f, 100, 100, 200, 100,
            StreamProfile.Scale.FIT, OutputDisplayArea(),
        ))
    }

    @Test
    fun cropUsesTheVisiblePartAndClamps() {
        val content = OutputGeometry.contentRect(
            100, 100, 200, 100, StreamProfile.Scale.CROP, OutputDisplayArea(),
        )!!
        assertEquals(-50f, content.left, 0.01f)
        assertEquals(150f, content.right, 0.01f)
        assertEquals(100 to 50, OutputGeometry.mapTouch(
            0.5f, 0.5f, 100, 100, 200, 100,
            StreamProfile.Scale.CROP, OutputDisplayArea(),
        ))
        assertEquals(50 to 50, OutputGeometry.mapTouch(
            0f, 0.5f, 100, 100, 200, 100,
            StreamProfile.Scale.CROP, OutputDisplayArea(),
        ))
    }
}

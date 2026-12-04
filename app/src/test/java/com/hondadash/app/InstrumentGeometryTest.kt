package com.hondadash.app

import org.junit.Assert.*
import org.junit.Test

class InstrumentGeometryTest {
    private val profile = StreamProfile.honda()
    private fun geometry(sourceW: Int, sourceH: Int, scale: StreamProfile.Scale = StreamProfile.Scale.FIT,
                         area: OutputDisplayArea = OutputDisplayArea()) =
        InstrumentGeometry.create(400, 300, sourceW, sourceH,
            StreamProfile(400, 300, 30, 3_000_000, 0, 0, scale), area)

    @Test fun fitIgnoresBarsAndMapsActualImageCorners() {
        val g = geometry(800, 400) // image occupies y=50..250
        assertNull(g.point(.5f, .1f))
        val start = g.point(0f, 50f / 300)!!
        val end = g.point(1f, 250f / 300)!!
        assertEquals(0f, start.first, .0001f)
        assertEquals(0f, start.second, .0001f)
        assertEquals(1f, end.first, .0001f)
        assertEquals(1f, end.second, .0001f)
    }

    @Test fun cropMapsVisibleSliceRatherThanWholeSource() {
        val g = geometry(800, 400, StreamProfile.Scale.CROP)
        assertEquals(1f / 6, g.point(0f, .5f)!!.first, .0001f)
        assertEquals(5f / 6, g.point(1f, .5f)!!.first, .0001f)
        assertEquals(0f, geometry(800, 400, StreamProfile.Scale.CROP_LEFT).point(0f, .5f)!!.first, .0001f)
        assertEquals(1f, geometry(800, 400, StreamProfile.Scale.CROP_RIGHT).point(1f, .5f)!!.first, .0001f)
    }

    @Test fun marginsAndScaleShareTheDrawnRectangle() {
        val g = geometry(600, 400, area = OutputDisplayArea(40, 60, 50, 50))
        assertNull(g.point(.05f, .5f))
        val center = g.point(190f / 400, .5f)!!
        assertEquals(.5f, center.first, .0001f)
        assertEquals(.5f, center.second, .0001f)
    }

    @Test fun releaseOutsideVisibleAreaStillEndsAcceptedGesture() {
        val gesture = InstrumentGesture()
        val g = geometry(800, 400)
        assertNull(gesture.point(0, .5f, 0f, g))
        assertNull(gesture.point(1, .5f, .5f, g))
        assertNotNull(gesture.point(0, .5f, .5f, g))
        assertNotNull(gesture.point(2, .5f, 0f, g))
        assertNotNull(gesture.point(1, .5f, 0f, g))
        assertNull(gesture.point(2, .5f, .5f, g))
    }

    @Test fun gestureUsesItsOriginalDrawnSnapshot() {
        val gesture = InstrumentGesture()
        assertNotNull(gesture.point(0, .5f, .5f, geometry(800, 400)))
        val up = gesture.point(1, 0f, .5f, geometry(800, 400, StreamProfile.Scale.CROP))!!
        assertEquals(0f, up.first, .0001f)
    }

    @Test fun minimumCanvasDoesNotInventExtraPixels() {
        val g = InstrumentGeometry.create(64, 64, 64, 64, profile, OutputDisplayArea(999, 999, 999, 999))
        assertEquals(0f, g.left, .0001f)
        assertEquals(64f, g.right, .0001f)
    }
}

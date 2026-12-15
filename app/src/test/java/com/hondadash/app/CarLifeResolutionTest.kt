package com.hondadash.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLifeResolutionTest {
    @Test fun defaultInstrumentModeScalesToHighResolutionAndKeepsOrientation() {
        assertEquals(1920 to 1080,
            resolveCarLifeCanvas(CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL, 768, 432, 1080, 2400))
        assertEquals(1080 to 1432,
            resolveCarLifeCanvas(CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL, 480, 638, 1080, 2400))
        assertEquals(1840 to 1080,
            resolveCarLifeCanvas(CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL, 1024, 600, 1080, 2400))
    }

    @Test fun smoothAndPhoneAndPresetModesResolveToExpectedSizes() {
        assertEquals(1104 to 624,
            resolveCarLifeCanvas(CarLifeResolutionMode.INSTRUMENT_SMOOTH, 768, 432, 1080, 2400))
        assertEquals(1920 to 864,
            resolveCarLifeCanvas(CarLifeResolutionMode.PHONE_PROPORTIONAL, 480, 638, 1080, 2400))
        assertEquals(1920 to 1080,
            resolveCarLifeCanvas(CarLifeResolutionMode.HD_1080, 480, 638, 1080, 2400))
        assertEquals(1600 to 900,
            resolveCarLifeCanvas(CarLifeResolutionMode.HD_900, 480, 638, 1080, 2400))
        assertEquals(1280 to 720,
            resolveCarLifeCanvas(CarLifeResolutionMode.HD_720, 480, 638, 1080, 2400))
        assertEquals(848 to 480,
            resolveCarLifeCanvas(CarLifeResolutionMode.SD_480, 480, 638, 1080, 2400))
    }

    @Test fun proportionalCanvasAlwaysStaysWithinBoundsAndAlignsTo8() {
        for ((w, h) in listOf(320 to 240, 480 to 638, 768 to 432, 1024 to 600, 1600 to 770)) {
            val (outW, outH) = proportionalCanvasSize(w, h, forceLandscape = false)
            assertTrue(outW % 8 == 0 && outH % 8 == 0)
            assertTrue(outW in 320..1080 || outH in 320..1080)
            assertTrue(maxOf(outW, outH) <= 1920)
            assertTrue(minOf(outW, outH) <= 1080)
        }
    }
}

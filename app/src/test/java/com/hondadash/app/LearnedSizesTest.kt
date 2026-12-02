package com.hondadash.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 自动学习尺寸的解析与套用规则：宁可不学，也不能学坏。 */
class LearnedSizesTest {

    @Test
    fun formatRoundTripsThroughParse() {
        assertEquals("480x624", LearnedSizes.format(480, 624))
        assertEquals(480 to 624, LearnedSizes.parse("480x624"))
        assertEquals(1024 to 600, LearnedSizes.parse(" 1024X600 "))
    }

    @Test
    fun malformedSizesAreRejected() {
        listOf(null, "", "480", "480x", "axb", "480x625", "48x64", "1922x600", "480x624x1")
            .forEach { assertNull("应拒绝: $it", LearnedSizes.parse(it)) }
    }

    @Test
    fun learnedSizeTightensThePresetCap() {
        val capped = LearnedSizes.cap(StreamProfile.honda(), 480 to 638)
        assertEquals(480, capped.capWidth())
        assertEquals(624, capped.capHeight()) // 不能超过预设画布
    }

    @Test
    fun learnedSizeNeverEnlargesTheCap() {
        val capped = LearnedSizes.cap(StreamProfile.honda(), 800 to 480)
        assertEquals(480, capped.capWidth())
        assertEquals(480, capped.capHeight())
    }

    @Test
    fun missingRecordKeepsPresetUntouched() {
        val base = StreamProfile.honda()
        assertSame(base, LearnedSizes.cap(base, null))
    }

    @Test
    fun autoSizedProfileStaysAutomatic() {
        val auto = StreamProfile(480, 640, 30, 3_000_000, 0, 0, StreamProfile.Scale.FIT)
        assertSame(auto, LearnedSizes.cap(auto, 480 to 624))
        assertEquals(0, LearnedSizes.cap(auto, 480 to 624).capWidth())
    }

    @Test
    fun unusableLearnedSizeFallsBackToPreset() {
        val base = StreamProfile.honda()
        assertSame(base, LearnedSizes.cap(base, 10 to 10))
    }
}

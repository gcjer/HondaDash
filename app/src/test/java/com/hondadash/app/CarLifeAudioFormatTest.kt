package com.hondadash.app

import org.junit.Assert.*
import org.junit.Test

class CarLifeAudioFormatTest {
    private fun bytes(vararg values: Int) = values.map { it.toByte() }.toByteArray()

    @Test fun parsesActualCarPlusMediaAndTtsHeaders() {
        assertEquals(CarLifeAudioFormat(44_100, 2),
            CarLifeAudioFormat.parse(bytes(8, 0xc4, 0xd8, 2, 16, 2, 24, 16)))
        assertEquals(CarLifeAudioFormat(16_000, 1),
            CarLifeAudioFormat.parse(bytes(8, 0x80, 0x7d, 16, 1, 24, 16)))
    }

    @Test fun supportsChannelMasksAndBitDepthWithoutSilentlyAssuming16Bits() {
        assertEquals(CarLifeAudioFormat(16_000, 1, 8),
            CarLifeAudioFormat.parse(bytes(8, 0x80, 0x7d, 16, 4, 24, 8)))
        assertEquals(CarLifeAudioFormat(16_000, 2, 16),
            CarLifeAudioFormat.parse(bytes(8, 0x80, 0x7d, 16, 12, 24, 2)))
        assertNull(CarLifeAudioFormat.parse(bytes(8, 0x80, 0x7d, 16, 2, 24, 32)))
    }

    @Test fun rejectsTruncatedInvalidAndMissingParameters() {
        listOf(bytes(), bytes(8, 0x80), bytes(8, 0x80, 0x7d, 16),
            bytes(8, 0x80, 0x7d, 16, 6), bytes(8, 0, 16, 2), bytes(0)).forEach {
            assertNull(CarLifeAudioFormat.parse(it))
        }
    }

    @Test fun skipsUnknownProtobufFieldsAndRejectsOversizedFields() {
        val valid = bytes(8, 0x80, 0x7d, 16, 1, 34, 2, 99, 100)
        assertEquals(CarLifeAudioFormat(16_000, 1), CarLifeAudioFormat.parse(valid))
        assertNull(CarLifeAudioFormat.parse(bytes(8, 0x80, 0x7d, 16, 1, 34, 30, 99)))
    }

    @Test fun retriesPartialAudioTrackWritesFromCorrectOffset() {
        val calls = mutableListOf<Pair<Int, Int>>()
        assertTrue(writeCarLifeAudio(ByteArray(10), { true }) { offset, size ->
            calls += offset to size
            minOf(4, size)
        })
        assertEquals(listOf(0 to 10, 4 to 6, 8 to 2), calls)
    }

    @Test fun treatsErrorCodesAndZeroWriteAsFailureAndStopsWhenCancelled() {
        assertFalse(writeCarLifeAudio(ByteArray(8), { true }) { _, _ -> -6 })
        assertFalse(writeCarLifeAudio(ByteArray(8), { true }) { _, _ -> 0 })
        var active = true
        var writes = 0
        assertFalse(writeCarLifeAudio(ByteArray(8), { active }) { _, _ ->
            writes++
            active = false
            4
        })
        assertEquals(1, writes)
    }
}

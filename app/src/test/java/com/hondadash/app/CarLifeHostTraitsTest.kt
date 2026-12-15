package com.hondadash.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLifeHostTraitsTest {
    @Test fun carWithAnnounces41AndDefersChannels() {
        assertTrue(CarWithSender.protocolMinor == 1)
        assertTrue(CarWithSender.defersChannels)
        assertTrue(CarWithSender.officialDeviceInfo)
    }

    @Test fun otherHostsKeepOppoCompatibleDefaults() {
        for (sender in listOf(CarPlusSender, HonorSender, VivoSender, CarLifeSender)) {
            assertFalse(sender.defersChannels)
            assertFalse(sender.officialDeviceInfo)
            assertTrue(sender.protocolMinor == 0)
        }
    }
}

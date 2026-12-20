package com.hondadash.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pTargetTest {
    @Test
    fun targetNormalizesMacAndMatchesPeer() {
        val target = Target(" NWZ150-7 ", "AA:BB:CC:DD:EE:FF")
        assertTrue(target.matches("NWZ150-7", "aa:bb:cc:dd:ee:ff"))
        assertFalse(target.matches("OTHER", "aa:bb:cc:dd:ee:ff"))
    }

    @Test
    fun ownerMatchesDeviceNameOrGroupNetworkName() {
        val target = Target("NWZ150-7", "aa:bb:cc:dd:ee:ff")
        assertTrue(target.matchesOwner("NWZ150-7", "DIRECT-xx", "AA:BB:CC:DD:EE:FF"))
        assertTrue(target.matchesOwner("DIRECT-xx", "NWZ150-7", "AA:BB:CC:DD:EE:FF"))
        assertFalse(target.matchesOwner("OTHER", "DIRECT-xx", "AA:BB:CC:DD:EE:FF"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun targetRejectsInvalidMac() {
        Target("NWZ150-7", "not-a-mac")
    }

    @Test
    fun dashboardNameFilterAcceptsKnownFamiliesOnly() {
        assertTrue(P2pController.looksLikeDashboard("NWZ150"))
        assertTrue(P2pController.looksLikeDashboard("nwf125"))
        assertTrue(P2pController.looksLikeDashboard("Honda-7inch"))
        assertFalse(P2pController.looksLikeDashboard("Pixel 9"))
        assertFalse(P2pController.looksLikeDashboard(""))
    }
}

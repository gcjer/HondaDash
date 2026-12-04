package com.hondadash.app

import org.junit.Assert.*
import org.junit.Test

class SourceLaunchGateTest {
    @Test fun rapidRelaunchDoesNotRestartPhoneHost() {
        val gate = SourceLaunchGate()
        assertTrue(gate.allow(0))
        assertFalse(gate.allow(100))
        assertFalse(gate.allow(2999))
        assertTrue(gate.allow(3000))
    }
}

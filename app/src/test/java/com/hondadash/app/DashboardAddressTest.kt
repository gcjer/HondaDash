package com.hondadash.app

import org.junit.Assert.*
import org.junit.Test

class DashboardAddressTest {
    @Test fun acceptsLiteralIpv4() {
        assertTrue(isDashboardIpv4("192.168.49.1"))
        assertTrue(isDashboardIpv4("10.0.0.1"))
    }
    @Test fun rejectsValuesThatCouldFallBackToWrongGateway() {
        listOf("", "192.168.1.999", "192.168.1", "router.local", " 192.168.1.1", "1..2.3",
            "-1.2.3.4", "0.0.0.0", "255.255.255.255").forEach {
            assertFalse(it, isDashboardIpv4(it))
        }
    }
}

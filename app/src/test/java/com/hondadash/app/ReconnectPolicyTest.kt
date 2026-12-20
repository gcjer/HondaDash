package com.hondadash.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectPolicyTest {
    @Test fun routeBackoffIsCapped() {
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 10_000L, 10_000L),
            (0..5).map(ReconnectPolicy::routeDelayMs),
        )
    }

    @Test fun outputBackoffIsCapped() {
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L),
            (0..5).map(ReconnectPolicy::outputDelayMs),
        )
    }

    @Test fun sourceBackoffIsCapped() {
        assertEquals(
            listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L),
            (0..5).map(ReconnectPolicy::sourceDelayMs),
        )
    }

    @Test fun negativeAttemptUsesInitialDelay() {
        assertEquals(1_000L, ReconnectPolicy.routeDelayMs(-3))
        assertEquals(30_000L, ReconnectPolicy.sourceDelayMs(99))
    }
}

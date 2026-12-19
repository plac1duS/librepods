package me.kavishdevar.librepods.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateProbeSessionTest {
    @Test
    fun firstSampleWindowStartsAfterDiscoveryAndHandshake() {
        val session = HeartRateProbeSession()
        assertNull(session.timeout(30_000L))
        assertFalse(session.acceptSample(31_000L))
        session.beginSampling(32_000L)
        assertNull(session.timeout(41_999L))
        assertEquals(HeartRateProbeSession.Timeout.FIRST_SAMPLE, session.timeout(42_000L))
    }

    @Test
    fun stallUsesMostRecentReadingEvenDuringWarmup() {
        val session = HeartRateProbeSession()
        session.beginSampling(0L)
        assertFalse(session.acceptSample(9_000L))
        assertNull(session.timeout(14_999L))
        assertEquals(HeartRateProbeSession.Timeout.STALLED, session.timeout(15_000L))
    }

    @Test
    fun transientStallsAfterRecoveryDoNotExhaustLifetimeRetryBudget() {
        val session = HeartRateProbeSession()
        repeat(6) { attempt ->
            val start = attempt * 12_000L
            session.beginSampling(start)
            repeat(3) { assertFalse(session.acceptSample(start + it * 1_000L)) }
            assertTrue(session.acceptSample(start + 3_000L))
            assertEquals(HeartRateProbeSession.Timeout.STALLED, session.timeout(start + 9_000L))
            assertEquals(500L, session.endAttempt())
            assertFalse(session.acceptSample(start + 9_100L))
            assertNull(session.lastSampleAt)
        }
    }

    @Test
    fun consecutiveFailuresStayBoundedWhenOnlyWarmupReadingsArrive() {
        val session = HeartRateProbeSession()
        listOf(500L, 1_000L, 2_000L, null).forEachIndexed { i, expectedDelay ->
            session.beginSampling(i * 10_000L)
            assertFalse(session.acceptSample(i * 10_000L + 1_000L))
            assertEquals(expectedDelay, session.endAttempt())
        }
    }
}

package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.services.HeadTrackingSession.Client
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadTrackingSessionTest {
    private var now = 1L
    private var alternate = true
    private var writesSucceed = true
    private val commands = mutableListOf<String>()
    private val session = HeadTrackingSession({ now }, { alternate }) { start, useAlternate ->
        val action = if (start) "start" else "stop"
        val service = if (useAlternate) 16 else 14
        commands.add("$action $service")
        writesSucceed
    }

    @Test
    fun stoppingPlaybackAndConnectionWarmupDoesNotCancelGesturesOrScreen() {
        session.connected()
        session.request(Client.WARMUP, true)
        session.request(Client.SCREEN, true)
        session.request(Client.SPATIAL_AUDIO, true)
        session.request(Client.GESTURES, true)
        session.request(Client.WARMUP, false)
        session.request(Client.SPATIAL_AUDIO, false)
        session.request(Client.SCREEN, false)
        assertTrue(session.active)
        assertEquals(listOf("start 16"), commands)
        session.request(Client.GESTURES, false)
        assertEquals(listOf("start 16", "stop 16"), commands)
        assertFalse(session.needsMonitoring)
    }

    @Test
    fun duplicatePlaybackDoesNotResetATrackerReceivingPackets() {
        session.connected()
        session.request(Client.SPATIAL_AUDIO, true)
        now += 10_000
        session.onPacket()
        session.request(Client.SPATIAL_AUDIO, true)
        session.checkForStall()
        assertEquals(now, session.lastPacketMs)
        assertEquals(listOf("start 16"), commands)
    }

    @Test
    fun reconnectResumesScreenButDoesNotAssumeOldPlaybackOrWarmup() {
        session.request(Client.SCREEN, true)
        assertFalse(session.active)
        session.connected()
        session.request(Client.WARMUP, true)
        session.request(Client.SPATIAL_AUDIO, true)
        session.disconnected()
        assertFalse(session.active)
        session.connected()
        session.request(Client.SCREEN, false)
        assertEquals(listOf("start 16", "start 16", "stop 16"), commands)
    }

    @Test
    fun warmupExpiryDoesNotZeroMotionIntervalNeededByHeartRate() {
        session.connected()
        session.request(Client.WARMUP, true)
        session.setHeartRateMotionRequired(true, true)
        session.request(Client.WARMUP, false)
        assertEquals(listOf("start 16"), commands)
        assertFalse(session.active)
        session.setHeartRateMotionRequired(false, true)
        assertEquals(listOf("start 16", "stop 16"), commands)
    }

    @Test
    fun trackingSharesHeartRateMotionAndResumesItsOwnIntervalAfterwards() {
        session.connected()
        session.setHeartRateMotionRequired(true, true)
        session.request(Client.SPATIAL_AUDIO, true)
        now += 5_000
        session.checkForStall()
        assertTrue(session.active)
        assertTrue(commands.isEmpty())
        session.setHeartRateMotionRequired(false, true)
        assertEquals(listOf("start 16"), commands)
    }

    @Test
    fun legacyHeadTrackingCanStopIndependentlyOfHeartRate() {
        alternate = false
        session.connected()
        session.setHeartRateMotionRequired(true, true)
        session.request(Client.SCREEN, true)
        session.request(Client.SCREEN, false)
        session.setHeartRateMotionRequired(false, false)
        assertEquals(listOf("start 14", "stop 14"), commands)
    }

    @Test
    fun sharedMotionRecoversAfterAFailedStartAndKeepsMatchingPacketType() {
        session.connected()
        writesSucceed = false
        session.request(Client.SCREEN, true)
        assertFalse(session.active)
        session.setHeartRateMotionRequired(true, true)
        assertTrue(session.active)
        alternate = false
        writesSucceed = true
        session.setHeartRateMotionRequired(false, true)
        session.request(Client.SCREEN, false)
        assertEquals(listOf("start 16", "start 16", "stop 16"), commands)
    }

    @Test
    fun failedStartIsRetriedOnlyWhileTrackingIsRequested() {
        session.connected()
        writesSucceed = false
        session.request(Client.SCREEN, true)
        assertFalse(session.active)
        writesSucceed = true
        now += 2_000
        session.checkForStall()
        assertTrue(session.active)
        session.request(Client.SCREEN, false)
        now += 2_000
        session.checkForStall()
        assertEquals(listOf("start 16", "start 16", "stop 16"), commands)
    }

    @Test
    fun retriesAreBoundedAndAFreshPacketRearmsRecovery() {
        session.connected()
        session.request(Client.GESTURES, true)
        repeat(10) {
            now += 2_000
            session.checkForStall()
        }
        assertEquals(4, commands.size)
        session.onPacket()
        now += 1_999
        session.checkForStall()
        assertEquals(4, commands.size)
        now++
        session.checkForStall()
        assertEquals(5, commands.size)
    }

    @Test
    fun puttingEarbudsBackInRearmsOnlyAnOpenSession() {
        session.connected()
        session.request(Client.SCREEN, true)
        repeat(5) {
            now += 2_000
            session.checkForStall()
        }
        assertEquals(4, commands.size)
        session.checkForStall(resumeAfterWear = true)
        assertEquals(5, commands.size)
        session.request(Client.SCREEN, false)
        now += 10_000
        session.checkForStall(resumeAfterWear = true)
        assertEquals("stop 16", commands.last())
    }
}

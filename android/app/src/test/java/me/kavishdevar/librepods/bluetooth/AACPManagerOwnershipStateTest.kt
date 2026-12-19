package me.kavishdevar.librepods.bluetooth

import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AACPManagerOwnershipStateTest {
    @Test
    fun ownershipChangesReplaceTheCachedReportEvenWhenTheValueChanges() {
        val manager = AACPManager()
        val ownership = ControlCommandIdentifiers.OWNS_CONNECTION
        assertNull(manager.confirmedOwnership)
        assertFalse(manager.owns)
        for (report in listOf(true, false, false, true)) {
            val value = if (report) 1.toByte() else 0.toByte()
            manager.setControlCommandStatusValue(ownership, byteArrayOf(value), confirmedByAirPods = true)
            assertEquals(report, manager.confirmedOwnership)
            assertEquals(report, manager.owns)
            assertEquals(value, manager.getControlCommandStatus(ownership)?.value?.single())
            assertEquals(1, manager.controlCommandStatusList.count { it.identifier == ownership })
        }
    }

    @Test
    fun outgoingOwnershipRequestDoesNotPretendAirPodsConfirmedIt() {
        assertFalse(
            AACPManager.shouldApplyControlStatusImmediately(
                ControlCommandIdentifiers.OWNS_CONNECTION,
                confirmedByAirPods = false
            )
        )
    }

    @Test
    fun receivedOwnershipAndOtherOutgoingControlsStillUpdateState() {
        assertTrue(
            AACPManager.shouldApplyControlStatusImmediately(
                ControlCommandIdentifiers.OWNS_CONNECTION,
                confirmedByAirPods = true
            )
        )
        assertTrue(
            AACPManager.shouldApplyControlStatusImmediately(
                ControlCommandIdentifiers.LISTENING_MODE,
                confirmedByAirPods = false
            )
        )
    }
}

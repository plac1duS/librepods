package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalBluetoothAddressTest {
    private val phone = "02:AA:BB:CC:DD:01"
    private val buds = "02:AA:BB:CC:DD:02"

    @Test
    fun normalizesCommonPhoneAddressFormats() {
        for (input in listOf(phone, "  02:aa:bb:cc:dd:01 ", "02-aa-bb-cc-dd-01", "02aabbccdd01")) {
            assertEquals(phone, LocalBluetoothAddress.normalize(input, buds))
        }
    }

    @Test
    fun missingOrMalformedPhoneAddressCannotBeInferredFromEarbuds() {
        for (input in listOf(null, "", "  ", "null", "02:AA:BB:CC:DD", "02:AA:BB-CC:DD:01",
            "02:AA:BB:CC:DD:GG", "02:AA:BB:CC:DD:01:02")) {
            assertEquals("", LocalBluetoothAddress.normalize(input, buds))
        }
    }

    @Test
    fun rejectsUnavailableAndPlaceholderAddresses() {
        for (input in listOf("00:00:00:00:00:00", "020000000000", "ff-ff-ff-ff-ff-ff")) {
            assertEquals("", LocalBluetoothAddress.normalize(input))
        }
    }

    @Test
    fun rejectsEarbudsRegardlessOfCaseAndSeparators() {
        assertEquals("", LocalBluetoothAddress.normalize("02aabbccdd02", buds))
        assertEquals("", LocalBluetoothAddress.normalize(buds, "02-aa-bb-cc-dd-02"))
    }
}

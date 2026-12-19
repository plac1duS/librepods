package me.kavishdevar.librepods.notifications

import me.kavishdevar.librepods.notifications.NotificationAnnouncementRoutePolicy.Output
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAnnouncementRoutePolicyTest {
    @Test
    fun `identical names cannot authorize other headphones and hidden addresses never prove the route`() {
        val phonePods = "AA:BB:CC:DD:EE:11"
        fun match(address: String?, label: String) =
            NotificationAnnouncementRoutePolicy.matchOutput(phonePods, "My buds", address, label)

        assertEquals(Output.EXACT, match(phonePods.lowercase(), "Headphones"))
        assertEquals(Output.OTHER, match("AA:BB:CC:DD:EE:22", "AirPods Pro 3"))
        assertEquals(Output.NAME_ONLY, match("02:00:00:00:00:00", "My buds"))
        assertEquals(Output.NAME_ONLY, match(null, "AirPods Pro 3"))
        assertEquals(Output.OTHER, match("", "Headphones"))
    }

    @Test
    fun `a fresh idle session needs an exact Android speech route before the ownership report`() {
        fun canAnnounce(confirmed: Boolean?, exactRoute: Boolean, streaming: Boolean = false, remote: Boolean = false) =
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = confirmed,
                remoteDeviceStreaming = streaming,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = remote,
                speechRoutedToAirPods = exactRoute
            )

        assertTrue(canAnnounce(null, true))
        assertFalse(canAnnounce(null, false))
        assertFalse(canAnnounce(false, true))
        assertFalse(canAnnounce(null, true, streaming = true))
        assertFalse(canAnnounce(null, true, remote = true))
    }

    @Test
    fun `allows announcement only when phone owns the AirPods audio route`() {
        assertTrue(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = true,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = false
            )
        )
    }

    @Test
    fun `allows announcement when AirPods confirm this phone is the active audio source`() {
        assertTrue(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = true,
                activeAudioSourceIsRemote = false
            )
        )
    }

    @Test
    fun `blocks announcement while Mac or another remote device is streaming`() {
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = true,
                remoteDeviceStreaming = true,
                activeAudioSourceIsLocal = true,
                activeAudioSourceIsRemote = false
            )
        )
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = true,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = true
            )
        )
    }

    @Test
    fun `fails closed while local ownership is unknown or lost`() {
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = false
            )
        )
    }
}

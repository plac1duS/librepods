/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.
*/

package me.kavishdevar.librepods.notifications

object NotificationAnnouncementRoutePolicy {
    enum class Output { EXACT, NAME_ONLY, OTHER }

    fun matchOutput(
        expectedAddress: String,
        expectedName: String?,
        deviceAddress: String?,
        deviceName: String
    ): Output {
        // A matching name cannot override a different device's real address.
        if (!deviceAddress.isNullOrBlank() && deviceAddress != "02:00:00:00:00:00" &&
            deviceAddress != "00:00:00:00:00:00"
        ) {
            return if (deviceAddress.equals(expectedAddress, ignoreCase = true)) Output.EXACT else Output.OTHER
        }
        val matchesName = deviceName.contains("AirPods", ignoreCase = true) ||
            (!expectedName.isNullOrBlank() && deviceName.contains(expectedName, ignoreCase = true))
        return if (matchesName) Output.NAME_ONLY else Output.OTHER
    }

    fun canAnnounce(
        localOwnsConnection: Boolean?,
        remoteDeviceStreaming: Boolean,
        activeAudioSourceIsLocal: Boolean,
        activeAudioSourceIsRemote: Boolean,
        speechRoutedToAirPods: Boolean = false
    ): Boolean {
        if (remoteDeviceStreaming || activeAudioSourceIsRemote) return false
        // A fresh, idle connection may have neither an ownership report nor a playing
        // source. Only an exact, exclusive Android speech route can fill that gap.
        return localOwnsConnection == true || activeAudioSourceIsLocal ||
            (localOwnsConnection == null && speechRoutedToAirPods)
    }
}

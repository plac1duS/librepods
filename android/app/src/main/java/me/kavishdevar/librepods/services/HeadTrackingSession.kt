/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.
*/

package me.kavishdevar.librepods.services

/** All transitions run on the service's main thread. The AACP reader only reports packets. */
internal class HeadTrackingSession(
    private val elapsedMs: () -> Long,
    private val useAlternatePackets: () -> Boolean,
    private val send: (start: Boolean, alternate: Boolean) -> Boolean
) {
    enum class Client { WARMUP, SCREEN, GESTURES, SPATIAL_AUDIO }

    private val clients = mutableSetOf<Client>()
    private var connected = false
    private var alternate = true
    private var heartRateUsesMotion = false
    private var lastAttemptMs = 0L
    private var retries = 0

    @Volatile
    var active = false
        private set

    @Volatile
    var lastPacketMs = 0L
        private set

    val needsMonitoring: Boolean
        get() = connected && clients.any { it != Client.WARMUP }

    fun connected() {
        connected = true
        if (clients.isNotEmpty()) {
            alternate = useAlternatePackets()
            start()
        }
    }

    fun disconnected() {
        connected = false
        active = false
        lastPacketMs = 0L
        heartRateUsesMotion = false
        // An open screen and a pending gesture survive a reconnect. Playback must
        // be confirmed again for the new socket before enabling the spatializer.
        clients.remove(Client.WARMUP)
        clients.remove(Client.SPATIAL_AUDIO)
    }

    fun request(client: Client, enabled: Boolean) {
        if (enabled) {
            val first = clients.isEmpty()
            clients.add(client)
            // Keep matching start and stop packets even if the user changes
            // the packet preference in the middle of a session.
            if (connected && first) alternate = useAlternatePackets()
            if (connected && (first || (retries >= MAX_RETRIES && lastPacketMs <= lastAttemptMs))) {
                start()
            }
        } else if (clients.remove(client) && clients.isEmpty()) {
            if (active && !(alternate && heartRateUsesMotion)) send(false, alternate)
            active = false
            lastPacketMs = 0L
        }
    }

    // The Pro 3 HRM startup sequence writes a 20 ms interval to DEVMOTION6
    // (service 16), also used by alternate tracking. Never zero it mid-workout.
    fun setHeartRateMotionRequired(required: Boolean, sendStop: Boolean) {
        if (heartRateUsesMotion == required) return
        heartRateUsesMotion = required
        if (!connected) return
        if (required) {
            // A previous write may have failed. The workout now supplies
            // motion packets without a second tracking command.
            if (clients.isNotEmpty() && alternate) active = true
        } else if (sendStop) {
            if (clients.isNotEmpty() && alternate) start() else send(false, true)
        }
    }

    private fun start() {
        retries = 0
        lastAttemptMs = elapsedMs()
        lastPacketMs = 0L
        active = (alternate && heartRateUsesMotion) || send(true, alternate)
    }

    fun onPacket() {
        if (active) lastPacketMs = elapsedMs()
    }

    /** Bound retries per outage. Fresh packets re-arm recovery for the next stall. */
    fun checkForStall(resumeAfterWear: Boolean = false) {
        if (!needsMonitoring) return
        val now = elapsedMs()
        val lastPacket = lastPacketMs
        if (resumeAfterWear || lastPacket > lastAttemptMs) retries = 0
        if (now - maxOf(lastPacket, lastAttemptMs) < STALL_MS || retries >= MAX_RETRIES) return
        if (alternate && heartRateUsesMotion) return
        retries++
        lastAttemptMs = now
        active = send(true, alternate) || active
    }

    private companion object {
        const val STALL_MS = 2_000L
        const val MAX_RETRIES = 3
    }
}

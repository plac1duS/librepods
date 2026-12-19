/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.
*/

package me.kavishdevar.librepods.notifications

data class NotificationAnnouncement(
    val conversationKey: String,
    val spokenText: String,
    val sourcePackage: String,
    val notificationKey: String,
    val retried: Boolean = false
) {
    val signature: String get() = "$notificationKey\u0000$spokenText"
}

enum class NotificationAnnouncementOfferResult {
    ADDED,
    REPLACED,
    ADDED_AFTER_EVICTION
}

/**
 * Keeps at most one waiting announcement per conversation.
 *
 * The first message is spoken immediately by the service. While it is being spoken,
 * newer messages replace the waiting item for that conversation, so Xiaomi's speech
 * stack receives only the first and the latest notification content.
 */
class LatestNotificationAnnouncementQueue(
    private val maxPendingConversations: Int
) {
    init {
        require(maxPendingConversations > 0)
    }

    private val pendingByConversation = LinkedHashMap<String, NotificationAnnouncement>()

    fun offer(announcement: NotificationAnnouncement): NotificationAnnouncementOfferResult {
        val replacing = pendingByConversation.containsKey(announcement.conversationKey)
        val evicted = !replacing && pendingByConversation.size >= maxPendingConversations
        if (evicted) {
            pendingByConversation.remove(pendingByConversation.keys.first())
        }
        pendingByConversation[announcement.conversationKey] = announcement
        return when {
            replacing -> NotificationAnnouncementOfferResult.REPLACED
            evicted -> NotificationAnnouncementOfferResult.ADDED_AFTER_EVICTION
            else -> NotificationAnnouncementOfferResult.ADDED
        }
    }

    fun poll(): NotificationAnnouncement? {
        val firstKey = pendingByConversation.keys.firstOrNull() ?: return null
        return pendingByConversation.remove(firstKey)
    }

    fun contains(announcement: NotificationAnnouncement): Boolean =
        pendingByConversation[announcement.conversationKey]?.signature == announcement.signature

    fun retry(announcement: NotificationAnnouncement): Boolean {
        // Never evict or overwrite a newer message to replay one that failed.
        if (announcement.retried || pendingByConversation.size >= maxPendingConversations ||
            announcement.conversationKey in pendingByConversation
        ) return false
        offer(announcement.copy(retried = true))
        return true
    }

    fun removeBlocked(filter: AnnouncementAppFilter) {
        pendingByConversation.values.removeAll { !filter.allows(it.sourcePackage) }
    }

    fun clear() {
        pendingByConversation.clear()
    }

    fun size(): Int = pendingByConversation.size
}

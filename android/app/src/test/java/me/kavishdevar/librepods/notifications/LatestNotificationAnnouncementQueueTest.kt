package me.kavishdevar.librepods.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LatestNotificationAnnouncementQueueTest {
    private fun announcement(key: String, text: String, app: String = "chat") =
        NotificationAnnouncement(key, text, app, key)

    @Test
    fun `retry is bounded and does not overwrite a newer message or evict other conversations`() {
        val queue = LatestNotificationAnnouncementQueue(2)
        val first = announcement("a", "older")
        assertEquals(true, queue.retry(first))
        assertEquals(true, queue.contains(first))
        assertEquals(false, queue.retry(queue.poll()!!))
        queue.offer(announcement("a", "newer"))
        assertEquals(false, queue.retry(first))
        queue.offer(announcement("b", "second"))
        assertEquals(false, queue.retry(announcement("c", "third")))
        assertEquals("newer", queue.poll()?.spokenText)
        assertEquals("second", queue.poll()?.spokenText)
    }

    @Test
    fun `changing the app filter removes only blocked waiting messages including retries`() {
        val queue = LatestNotificationAnnouncementQueue(3)
        queue.retry(announcement("a", "retry", "chat"))
        queue.offer(announcement("b", "keep", "mail"))
        queue.offer(announcement("c", "remove", "chat"))
        queue.removeBlocked(AnnouncementAppFilter(AnnouncementAppFilter.Mode.ALLOWLIST, setOf("mail")))
        assertEquals("keep", queue.poll()?.spokenText)
        assertNull(queue.poll())
    }

    @Test
    fun `same conversation keeps only latest waiting message`() {
        val queue = LatestNotificationAnnouncementQueue(maxPendingConversations = 3)

        queue.offer(announcement("wechat-zhang", "微信，张三：第二条"))
        queue.offer(announcement("wechat-zhang", "微信，张三：第三条"))
        queue.offer(announcement("wechat-zhang", "微信，张三：第四条"))

        assertEquals(
            announcement("wechat-zhang", "微信，张三：第四条"),
            queue.poll()
        )
        assertNull(queue.poll())
    }

    @Test
    fun `different conversations each retain their latest message`() {
        val queue = LatestNotificationAnnouncementQueue(maxPendingConversations = 3)

        queue.offer(announcement("wechat-zhang", "微信，张三：第二条"))
        queue.offer(announcement("messages-li", "信息，李四：你好"))
        queue.offer(announcement("wechat-zhang", "微信，张三：最新一条"))

        assertEquals("微信，张三：最新一条", queue.poll()?.spokenText)
        assertEquals("信息，李四：你好", queue.poll()?.spokenText)
    }

    @Test
    fun `oldest conversation is dropped when capacity is exceeded`() {
        val queue = LatestNotificationAnnouncementQueue(maxPendingConversations = 2)

        assertEquals(
            NotificationAnnouncementOfferResult.ADDED,
            queue.offer(announcement("first", "第一条"))
        )
        assertEquals(
            NotificationAnnouncementOfferResult.ADDED,
            queue.offer(announcement("second", "第二条"))
        )
        assertEquals(
            NotificationAnnouncementOfferResult.ADDED_AFTER_EVICTION,
            queue.offer(announcement("third", "第三条"))
        )

        assertEquals("第二条", queue.poll()?.spokenText)
        assertEquals("第三条", queue.poll()?.spokenText)
    }

    @Test
    fun `offer reports replacement without increasing queue size`() {
        val queue = LatestNotificationAnnouncementQueue(maxPendingConversations = 2)

        assertEquals(
            NotificationAnnouncementOfferResult.ADDED,
            queue.offer(announcement("wechat-zhang", "第二条"))
        )
        assertEquals(
            NotificationAnnouncementOfferResult.REPLACED,
            queue.offer(announcement("wechat-zhang", "最新一条"))
        )
        assertEquals(1, queue.size())
    }
}

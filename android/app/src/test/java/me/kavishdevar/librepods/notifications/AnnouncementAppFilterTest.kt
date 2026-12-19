package me.kavishdevar.librepods.notifications

import me.kavishdevar.librepods.notifications.AnnouncementAppFilter.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementAppFilterTest {
    @Test
    fun `existing users keep all eligible apps until they choose a filter`() {
        val filter = AnnouncementAppFilter()
        assertTrue(filter.allows("com.tencent.mm"))
        assertTrue(filter.allows("com.example.chat"))
    }

    @Test
    fun `empty allowlist is silent and empty blocklist allows everything`() {
        assertFalse(AnnouncementAppFilter(Mode.ALLOWLIST).allows("com.tencent.mm"))
        assertTrue(AnnouncementAppFilter(Mode.BLOCKLIST).allows("com.tencent.mm"))
    }

    @Test
    fun `allowlist compares the exact package and updates without mutating the original`() {
        val initial = AnnouncementAppFilter(Mode.ALLOWLIST)
        val filter = initial.toggle("com.tencent.mm")
        assertTrue(filter.allows("com.tencent.mm"))
        assertFalse(filter.allows("com.tencent.mm.example"))
        assertFalse(filter.allows("com.tencent"))
        assertFalse(initial.allows("com.tencent.mm"))
        assertEquals(initial, filter.toggle("com.tencent.mm"))
    }

    @Test
    fun `switching modes preserves separate selections`() {
        val allow = AnnouncementAppFilter(Mode.ALLOWLIST).toggle("chat")
        val block = allow.copy(mode = Mode.BLOCKLIST).toggle("game")
        assertTrue(block.allows("chat"))
        assertTrue(block.allows("mail"))
        assertFalse(block.allows("game"))
        val all = block.copy(mode = Mode.ALL)
        assertTrue(all.allows("game"))
        val restored = all.copy(mode = Mode.ALLOWLIST)
        assertEquals(setOf("chat"), restored.selection)
        assertFalse(restored.allows("mail"))
        assertEquals(setOf("game"), restored.copy(mode = Mode.BLOCKLIST).selection)
    }
}

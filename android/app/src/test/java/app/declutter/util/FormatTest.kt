package app.declutter.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

    @Test
    fun `bytes uses 1024 based units`() {
        assertEquals("0 B", Format.bytes(0))
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1.5 KB", Format.bytes(1536))
        assertEquals("1.0 MB", Format.bytes(1L shl 20))
        assertEquals("120 GB", Format.bytes(120L shl 30))
    }

    @Test
    fun `plural picks singular for exactly one`() {
        assertEquals("1 item", Format.plural(1, "item"))
        assertEquals("0 items", Format.plural(0, "item"))
        assertEquals("2 copies", Format.plural(2L, "copy", "copies"))
    }

    @Test
    fun `ago gives rough human ages`() {
        val now = 1_000L * 86_400_000L
        val day = 86_400_000L
        assertEquals("today", Format.ago(now - 1000, now))
        assertEquals("yesterday", Format.ago(now - day - 1000, now))
        assertEquals("10 days ago", Format.ago(now - 10 * day, now))
        assertEquals("3 months ago", Format.ago(now - 100 * day, now))
        assertEquals("2 years ago", Format.ago(now - 800 * day, now))
        assertEquals("unknown", Format.ago(0, now))
    }
}

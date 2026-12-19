package app.declutter.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AppStorageTest {

    private val mb = 1024L * 1024
    private val maps = AppStorage("com.maps", "Maps", appBytes = 100 * mb, dataBytes = 400 * mb, cacheBytes = 300 * mb)
    private val chat = AppStorage("com.chat", "chat", appBytes = 80 * mb, dataBytes = 900 * mb, cacheBytes = 20 * mb)
    private val notes = AppStorage("com.notes", "Notes", appBytes = 10 * mb, dataBytes = 5 * mb, cacheBytes = 1 * mb)
    private val report = AppStorageReport(listOf(notes, maps, chat))

    @Test
    fun `totals add app and data, cache is part of data`() {
        assertEquals(500 * mb, maps.totalBytes)
        assertEquals(100 * mb, maps.userDataBytes)
        assertEquals(1495 * mb, report.totalBytes)
        assertEquals(321 * mb, report.cacheBytes)
    }

    @Test
    fun `sorts by total, cache or data`() {
        assertEquals(listOf("chat", "Maps", "Notes"), report.sorted(AppSort.TOTAL).map { it.label })
        assertEquals(listOf("Maps", "chat", "Notes"), report.sorted(AppSort.CACHE).map { it.label })
        assertEquals(listOf("chat", "Maps", "Notes"), report.sorted(AppSort.DATA).map { it.label })
    }

    @Test
    fun `ties are ordered by name, ignoring case`() {
        val a = AppStorage("a", "beta", 1, 1, 0)
        val b = AppStorage("b", "Alpha", 1, 1, 0)
        assertEquals(listOf("Alpha", "beta"), AppStorageReport(listOf(a, b)).sorted(AppSort.TOTAL).map { it.label })
    }

    @Test
    fun `only apps with a sizeable cache are worth clearing`() {
        assertEquals(listOf("Maps"), report.worthClearing().map { it.label })
    }

    @Test
    fun `odd numbers from the system never go negative`() {
        assertEquals(0L, AppStorage("x", "x", 0, dataBytes = 5, cacheBytes = 9).userDataBytes)
    }
}

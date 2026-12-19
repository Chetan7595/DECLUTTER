package app.declutter.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StorageTrendTest {

    private fun sample(day: Long, free: Long) = StorageSample(day, free, 1_000)

    @Test
    fun `a new reading on the same day replaces the earlier one`() {
        val samples = StorageTrend.add(listOf(sample(10, 500), sample(11, 400)), sample(11, 450))
        assertEquals(listOf(sample(10, 500), sample(11, 450)), samples)
    }

    @Test
    fun `days older than the keep window are dropped`() {
        val today = 1_000L
        val old = sample(today - StorageTrend.KEEP_DAYS, 1)
        val kept = sample(today - StorageTrend.KEEP_DAYS + 1, 2)
        assertEquals(listOf(kept, sample(today, 3)), StorageTrend.add(listOf(old, kept), sample(today, 3)))
    }

    @Test
    fun `samples stay sorted even when the clock went back`() {
        val samples = StorageTrend.add(listOf(sample(20, 1)), sample(18, 2))
        assertEquals(listOf(18L, 20L), samples.map { it.day })
    }

    @Test
    fun `last days keeps only the requested window`() {
        val samples = (1L..40L).map { sample(it, it) }
        val last = StorageTrend.lastDays(samples, today = 40, days = 30)
        assertEquals(11L, last.first().day)
        assertEquals(30, last.size)
    }

    @Test
    fun `change needs two samples`() {
        assertNull(StorageTrend.change(listOf(sample(1, 5))))
        assertEquals(-200L, StorageTrend.change(listOf(sample(1, 500), sample(2, 600), sample(3, 300))))
    }

    @Test
    fun `before and after never reports a negative gain`() {
        assertEquals(0L, BeforeAfter(freeBefore = 500, freeAfter = 400, totalBytes = 1_000).gained)
        assertEquals(100L, BeforeAfter(freeBefore = 400, freeAfter = 500, totalBytes = 1_000).gained)
    }
}

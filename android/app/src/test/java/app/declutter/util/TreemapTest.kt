package app.declutter.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

class TreemapTest {

    @Test
    fun `boxes fill the area in proportion to their sizes`() {
        val sizes = listOf(600L, 300L, 100L)
        val rects = Treemap.layout(sizes, 100f, 50f)
        assertEquals(3, rects.size)
        rects.forEach { r ->
            assertEquals(sizes[r.index] / 1000.0 * 5000.0, (r.width * r.height).toDouble(), 0.5)
        }
    }

    @Test
    fun `boxes stay inside the area and do not overlap`() {
        val sizes = listOf(50L, 40L, 30L, 20L, 10L, 8L, 5L, 3L, 1L)
        val rects = Treemap.layout(sizes, 300f, 200f)
        rects.forEach {
            assertTrue(it.x >= -0.01f && it.y >= -0.01f)
            assertTrue(it.x + it.width <= 300.01f && it.y + it.height <= 200.01f)
        }
        for (a in rects) for (b in rects) if (a !== b) {
            val overlapW = minOf(a.x + a.width, b.x + b.width) - maxOf(a.x, b.x)
            val overlapH = minOf(a.y + a.height, b.y + b.height) - maxOf(a.y, b.y)
            assertTrue("${a.index} overlaps ${b.index}", overlapW <= 0.01f || overlapH <= 0.01f)
        }
        assertEquals(300.0 * 200.0, rects.sumOf { (it.width * it.height).toDouble() }, 1.0)
    }

    @Test
    fun `equal sizes give near-square boxes`() {
        val rects = Treemap.layout(List(4) { 1L }, 100f, 100f)
        rects.forEach { assertTrue(max(it.width / it.height, it.height / it.width) < 1.01f) }
    }

    @Test
    fun `empty and zero sizes give no boxes`() {
        assertTrue(Treemap.layout(emptyList(), 100f, 100f).isEmpty())
        assertEquals(listOf(0), Treemap.layout(listOf(5L, 0L), 100f, 100f).map { it.index })
        assertTrue(Treemap.layout(listOf(5L), 0f, 100f).isEmpty())
    }
}

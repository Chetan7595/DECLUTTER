package app.declutter.util

import kotlin.math.max
import kotlin.math.min

/** A box of a treemap, in the same units as the area it was laid out in. */
data class TreemapRect(val index: Int, val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * Squarified treemap (Bruls, Huizing, van Wijk): boxes with areas in proportion to
 * [sizes], kept close to square so labels fit. [sizes] must be sorted largest first;
 * zero or negative sizes get no box. Same layout as the Windows app's space map.
 */
object Treemap {
    fun layout(sizes: List<Long>, width: Float, height: Float): List<TreemapRect> {
        val items = sizes.withIndex().filter { it.value > 0 }
        val total = items.sumOf { it.value }.toDouble()
        if (items.isEmpty() || width <= 0f || height <= 0f || total <= 0.0) return emptyList()
        val scale = width.toDouble() * height / total
        val areas = items.map { it.index to it.value * scale }

        val out = ArrayList<TreemapRect>(areas.size)
        var x = 0.0
        var y = 0.0
        var w = width.toDouble()
        var h = height.toDouble()
        var start = 0
        while (start < areas.size) {
            val side = min(w, h)
            var end = start + 1
            var rowSum = areas[start].second
            while (end < areas.size) {
                val next = rowSum + areas[end].second
                if (worst(areas, start, end + 1, next, side) > worst(areas, start, end, rowSum, side)) break
                rowSum = next
                end++
            }
            // Lay the row along the shorter side.
            val thickness = rowSum / side
            var offset = 0.0
            for (i in start until end) {
                val length = areas[i].second / thickness
                out += if (w >= h) {
                    TreemapRect(areas[i].first, x.toFloat(), (y + offset).toFloat(), thickness.toFloat(), length.toFloat())
                } else {
                    TreemapRect(areas[i].first, (x + offset).toFloat(), y.toFloat(), length.toFloat(), thickness.toFloat())
                }
                offset += length
            }
            if (w >= h) {
                x += thickness; w -= thickness
            } else {
                y += thickness; h -= thickness
            }
            start = end
        }
        return out
    }

    /** Worst aspect ratio of a row; lower is squarer. */
    private fun worst(areas: List<Pair<Int, Double>>, from: Int, to: Int, sum: Double, side: Double): Double {
        var maxA = 0.0
        var minA = Double.MAX_VALUE
        for (i in from until to) {
            maxA = max(maxA, areas[i].second)
            minA = min(minA, areas[i].second)
        }
        val s2 = side * side
        val sum2 = sum * sum
        return max(s2 * maxA / sum2, sum2 / (s2 * minA))
    }
}

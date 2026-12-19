package app.declutter.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.declutter.domain.model.StorageSample
import app.declutter.domain.model.StorageTrend
import app.declutter.ui.components.SectionCard
import app.declutter.ui.theme.StatusColors
import app.declutter.util.Format
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Free space per day over the last 30 days, as a small line chart. */
@Composable
fun TrendCard(trend: List<StorageSample>) {
    SectionCard {
        Text("Free space, last $TREND_DAYS days", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val change = StorageTrend.change(trend)
        if (change == null) {
            Text(
                "Declutter notes your free space once a day. The chart appears after a second day.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        val since = LocalDate.ofEpochDay(trend.first().day).format(DateTimeFormatter.ofPattern("d MMM"))
        Text(
            when {
                abs(change) < 1024L * 1024 -> "About the same as on $since"
                change > 0 -> "${Format.bytes(change)} more free than on $since"
                else -> "${Format.bytes(-change)} less free than on $since"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (change < -(1024L * 1024)) StatusColors.Warn else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        TrendChart(trend, Modifier.fillMaxWidth().height(96.dp))
        Spacer(Modifier.height(4.dp))
        Row {
            Text(since, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("${Format.bytes(trend.last().freeBytes)} free today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrendChart(trend: List<StorageSample>, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val first = trend.first().day
    val span = (trend.last().day - first).coerceAtLeast(1).toFloat()
    val min = trend.minOf { it.freeBytes }
    val max = trend.maxOf { it.freeBytes }
    // Pad the range so a flat line sits in the middle instead of on an edge.
    val pad = ((max - min) / 5).coerceAtLeast(64L * 1024 * 1024)
    val low = (min - pad).coerceAtLeast(0)
    val high = max + pad
    Canvas(
        modifier.semantics {
            contentDescription = "Free space went from ${Format.bytes(trend.first().freeBytes)} to ${Format.bytes(trend.last().freeBytes)}"
        },
    ) {
        fun point(s: StorageSample) = Offset(
            x = (s.day - first) / span * size.width,
            y = size.height - (s.freeBytes - low).toFloat() / (high - low) * size.height,
        )
        for (i in 0..2) {
            val y = size.height * i / 2f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        val path = Path().apply {
            trend.forEachIndexed { i, s -> point(s).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(point(trend.last()).x, size.height)
            lineTo(point(trend.first()).x, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.25f), line.copy(alpha = 0f))))
        drawPath(path, line, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(line, radius = 4.dp.toPx(), center = point(trend.last()))
    }
}

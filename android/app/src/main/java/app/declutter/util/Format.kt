package app.declutter.util

import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

/** Human-friendly formatting shared by every screen. */
object Format {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB")
    private const val DAY_MS = 86_400_000L

    /** `1536` → `1.5 KB`. Uses 1024-based units, like Windows and most file managers. */
    fun bytes(value: Long): String {
        if (value <= 0) return "0 B"
        val exp = floor(ln(value.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val scaled = value / 1024.0.pow(exp)
        return when {
            exp == 0 -> "$value B"
            scaled >= 100 -> String.format(Locale.US, "%.0f %s", scaled, units[exp])
            else -> String.format(Locale.US, "%.1f %s", scaled, units[exp])
        }
    }

    fun count(value: Long): String = NumberFormat.getIntegerInstance().format(value)

    fun count(value: Int): String = count(value.toLong())

    /** `1` → `1 item`, `3` → `3 items`. */
    fun plural(value: Long, one: String, many: String = one + "s"): String =
        "${count(value)} ${if (value == 1L) one else many}"

    fun plural(value: Int, one: String, many: String = one + "s"): String = plural(value.toLong(), one, many)

    /** Rough age such as `3 months ago`. */
    fun ago(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0) return "unknown"
        val days = (now - epochMs) / DAY_MS
        return when {
            days < 1 -> "today"
            days < 2 -> "yesterday"
            days < 31 -> "$days days ago"
            days < 365 -> "${(days / 30.4).toInt()} months ago"
            days < 730 -> "over a year ago"
            else -> "${days / 365} years ago"
        }
    }

    fun dateTime(epochMs: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))
}

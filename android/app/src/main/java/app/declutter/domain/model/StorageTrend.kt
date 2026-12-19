package app.declutter.domain.model

import kotlinx.serialization.Serializable

/** Free space on one day. [day] is days since 1970-01-01 in the phone's time zone. */
@Serializable
data class StorageSample(val day: Long, val freeBytes: Long, val totalBytes: Long)

/** Rules for the free-space history shown as a trend on Home. */
object StorageTrend {
    /** About four months of daily samples. */
    const val KEEP_DAYS = 120

    /** Adds today's sample, replacing an earlier one from the same day, and drops old days. */
    fun add(samples: List<StorageSample>, sample: StorageSample): List<StorageSample> =
        (samples.filter { it.day != sample.day } + sample)
            .filter { it.day > sample.day - KEEP_DAYS }
            .sortedBy { it.day }

    /** Samples from the last [days] days, oldest first. */
    fun lastDays(samples: List<StorageSample>, today: Long, days: Int): List<StorageSample> =
        samples.filter { it.day > today - days && it.day <= today }

    /** How much free space changed from the first to the last sample; null with fewer than two. */
    fun change(samples: List<StorageSample>): Long? =
        if (samples.size < 2) null else samples.last().freeBytes - samples.first().freeBytes
}

/** Free space just before and just after a clean-up. */
data class BeforeAfter(val freeBefore: Long, val freeAfter: Long, val totalBytes: Long) {
    val gained: Long get() = (freeAfter - freeBefore).coerceAtLeast(0)
}

/** App theme picked in Settings. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

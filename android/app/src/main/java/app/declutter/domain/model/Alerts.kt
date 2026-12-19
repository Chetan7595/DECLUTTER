package app.declutter.domain.model

/** What the user chose on the Settings screen. */
data class AlertSettings(
    /** Notify when free space drops below [thresholdPercent] of the storage. */
    val lowStorage: Boolean = true,
    val thresholdPercent: Int = 10,
    /** Scan once a week in the background and say how much could be freed. */
    val weeklyReminder: Boolean = false,
) {
    companion object {
        val THRESHOLDS = listOf(5, 10, 15, 20)
    }
}

/** When each notification was last shown, so they are not repeated too often. */
data class AlertMemory(
    val lowAlertAt: Long = 0,
    val reminderAt: Long = 0,
)

sealed interface LowStorageDecision {
    /** Storage is low and the user hasn't been told recently. */
    data class Notify(val freeBytes: Long, val freePercent: Int) : LowStorageDecision

    /** Storage is low, but the user was told recently. */
    data object AlreadyNotified : LowStorageDecision

    /** Storage is fine (again): forget the last alert and remove it. */
    data object Fine : LowStorageDecision

    data object Disabled : LowStorageDecision
}

object StorageAlertPolicy {
    private const val DAY_MS = 86_400_000L

    /** A low-storage alert is shown again after this long if space is still low. */
    const val REPEAT_LOW_ALERT_MS = 3 * DAY_MS

    /** Weekly, with half a day of slack because background work never runs to the minute. */
    const val REMINDER_INTERVAL_MS = 7 * DAY_MS - DAY_MS / 2

    fun freePercent(info: StorageInfo): Int =
        if (info.totalBytes <= 0) 100 else (info.freeBytes * 100 / info.totalBytes).toInt()

    fun isLow(info: StorageInfo, thresholdPercent: Int): Boolean =
        info.totalBytes > 0 && info.freeBytes * 100 < info.totalBytes * thresholdPercent

    fun checkLowStorage(info: StorageInfo, settings: AlertSettings, memory: AlertMemory, now: Long): LowStorageDecision =
        when {
            !settings.lowStorage -> LowStorageDecision.Disabled
            !isLow(info, settings.thresholdPercent) -> LowStorageDecision.Fine
            now - memory.lowAlertAt < REPEAT_LOW_ALERT_MS -> LowStorageDecision.AlreadyNotified
            else -> LowStorageDecision.Notify(info.freeBytes, freePercent(info))
        }

    fun isReminderDue(settings: AlertSettings, memory: AlertMemory, now: Long): Boolean =
        settings.weeklyReminder && now - memory.reminderAt >= REMINDER_INTERVAL_MS

    /** Junk plus files unused for months. Old APKs are in both, so they are counted once. */
    fun freeableBytes(junkBytes: Long, summary: ScanSummary?): Long =
        junkBytes + (summary?.let { it.unusedSize - it.unusedApkSize } ?: 0)
}

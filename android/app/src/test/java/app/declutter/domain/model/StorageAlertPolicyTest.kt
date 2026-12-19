package app.declutter.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageAlertPolicyTest {

    private val gb = 1024L * 1024 * 1024
    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun storage(freeGb: Long, totalGb: Long = 100) = StorageInfo(totalBytes = totalGb * gb, freeBytes = freeGb * gb)

    @Test
    fun `low means strictly below the chosen share of the storage`() {
        assertTrue(StorageAlertPolicy.isLow(storage(9), 10))
        assertFalse(StorageAlertPolicy.isLow(storage(10), 10))
        assertFalse(StorageAlertPolicy.isLow(StorageInfo(0, 0), 10))
    }

    @Test
    fun `notifies with the free space when low and not told recently`() {
        val d = StorageAlertPolicy.checkLowStorage(storage(4), AlertSettings(thresholdPercent = 5), AlertMemory(), now)
        assertEquals(LowStorageDecision.Notify(4 * gb, 4), d)
    }

    @Test
    fun `does not repeat within three days, then repeats while still low`() {
        val settings = AlertSettings()
        val toldTwoDaysAgo = AlertMemory(lowAlertAt = now - 2 * day)
        val toldFourDaysAgo = AlertMemory(lowAlertAt = now - 4 * day)
        assertEquals(LowStorageDecision.AlreadyNotified, StorageAlertPolicy.checkLowStorage(storage(5), settings, toldTwoDaysAgo, now))
        assertTrue(StorageAlertPolicy.checkLowStorage(storage(5), settings, toldFourDaysAgo, now) is LowStorageDecision.Notify)
    }

    @Test
    fun `fine once space is back, and nothing when switched off`() {
        assertEquals(LowStorageDecision.Fine, StorageAlertPolicy.checkLowStorage(storage(50), AlertSettings(), AlertMemory(now), now))
        assertEquals(
            LowStorageDecision.Disabled,
            StorageAlertPolicy.checkLowStorage(storage(1), AlertSettings(lowStorage = false), AlertMemory(), now),
        )
    }

    @Test
    fun `weekly reminder is due after about a week and only when enabled`() {
        val on = AlertSettings(weeklyReminder = true)
        assertFalse(StorageAlertPolicy.isReminderDue(on, AlertMemory(reminderAt = now - 6 * day), now))
        assertTrue(StorageAlertPolicy.isReminderDue(on, AlertMemory(reminderAt = now - 7 * day + day / 4), now))
        assertFalse(StorageAlertPolicy.isReminderDue(AlertSettings(), AlertMemory(reminderAt = 0), now))
    }
}

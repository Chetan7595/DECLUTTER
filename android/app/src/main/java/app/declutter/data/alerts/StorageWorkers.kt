package app.declutter.data.alerts

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.declutter.DeclutterApp
import app.declutter.data.system.StoragePermission
import app.declutter.domain.model.AlertSettings
import app.declutter.domain.model.LowStorageDecision
import app.declutter.domain.model.StorageAlertPolicy
import java.util.concurrent.TimeUnit

/** Daily: compares free space with the user's alert level. Cheap, so it has no constraints. */
class StorageCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as DeclutterApp).container
        val now = System.currentTimeMillis()
        val decision = StorageAlertPolicy.checkLowStorage(
            c.storageInfo.read(),
            c.alertSettings.settings.value,
            c.alertSettings.memory(),
            now,
        )
        when (decision) {
            is LowStorageDecision.Notify -> {
                c.storageNotifier.showLowStorage(decision.freeBytes, decision.freePercent)
                c.alertSettings.rememberLowAlert(now)
            }
            LowStorageDecision.Fine -> {
                c.storageNotifier.cancelLowStorage()
                c.alertSettings.rememberLowAlert(0)
            }
            LowStorageDecision.AlreadyNotified, LowStorageDecision.Disabled -> Unit
        }
        return Result.success()
    }
}

/**
 * Checked daily (only when the battery isn't low); once a week it scans storage
 * and says how much could be freed. The scan result is kept, so the app opens
 * with fresh numbers.
 */
class WeeklyCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as DeclutterApp).container
        val now = System.currentTimeMillis()
        if (!StorageAlertPolicy.isReminderDue(c.alertSettings.settings.value, c.alertSettings.memory(), now)) {
            return Result.success()
        }
        if (!StoragePermission.isGranted(applicationContext)) return Result.success()

        val result = c.scanRepository.scanAndWait() ?: return Result.retry()
        val junk = c.junkRepository.findJunk().sumOf { it.size }
        val freeable = StorageAlertPolicy.freeableBytes(junk, result.summary)
        if (freeable >= MIN_WORTH_MENTIONING) c.storageNotifier.showReminder(freeable)
        c.alertSettings.rememberReminder(now)
        return Result.success()
    }

    private companion object {
        const val MIN_WORTH_MENTIONING = 100L * 1024 * 1024
    }
}

/** Keeps the background work in line with the settings. Safe to call on every app start. */
object AlertScheduler {
    private const val STORAGE_CHECK = "storage-check"
    private const val WEEKLY_CLEANUP = "weekly-cleanup"
    private const val STORAGE_CHECK_NOW = "storage-check-now"

    /**
     * @param checkNow also check once right away, so a new alert level takes
     *   effect today instead of at the next daily run.
     */
    fun sync(context: Context, settings: AlertSettings, checkNow: Boolean = false) {
        val work = WorkManager.getInstance(context)
        if (settings.lowStorage) {
            work.enqueueUniquePeriodicWork(
                STORAGE_CHECK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<StorageCheckWorker>(1, TimeUnit.DAYS).build(),
            )
            if (checkNow) {
                work.enqueueUniqueWork(STORAGE_CHECK_NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<StorageCheckWorker>().build())
            }
        } else {
            work.cancelUniqueWork(STORAGE_CHECK)
        }
        if (settings.weeklyReminder) {
            work.enqueueUniquePeriodicWork(
                WEEKLY_CLEANUP,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WeeklyCleanupWorker>(1, TimeUnit.DAYS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        } else {
            work.cancelUniqueWork(WEEKLY_CLEANUP)
        }
    }
}

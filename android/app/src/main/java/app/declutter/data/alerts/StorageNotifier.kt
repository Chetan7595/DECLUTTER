package app.declutter.data.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.declutter.MainActivity
import app.declutter.R
import app.declutter.util.Format

/** Posts the storage notifications. Does nothing when the user turned notifications off. */
class StorageNotifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    fun canNotify(): Boolean =
        manager.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun showLowStorage(freeBytes: Long, freePercent: Int) {
        post(
            LOW_STORAGE_ID,
            title = "Storage almost full",
            text = "Only ${Format.bytes(freeBytes)} free ($freePercent%). Tap to see what you can clean up.",
        )
    }

    fun showReminder(freeableBytes: Long) {
        post(
            REMINDER_ID,
            title = "Weekly clean-up",
            text = "You could free about ${Format.bytes(freeableBytes)}. Tap to review it.",
        )
    }

    fun cancelLowStorage() = manager.cancel(LOW_STORAGE_ID)

    private fun post(id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel()
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(id, notification)
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Storage alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Low storage warnings and the weekly clean-up reminder"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "storage"
        const val LOW_STORAGE_ID = 1
        const val REMINDER_ID = 2
    }
}

package app.declutter.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.declutter.DeclutterApp
import app.declutter.MainActivity
import app.declutter.R
import app.declutter.domain.model.StorageAlertPolicy
import app.declutter.domain.model.StorageInfo
import app.declutter.util.Format

/** Home-screen widget with free space and a bar of used space. Tap opens Declutter. */
class StorageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val info = (context.applicationContext as DeclutterApp).container.storageInfo.read()
        ids.forEach { manager.updateAppWidget(it, views(context, info)) }
    }

    companion object {
        /** Redraws every placed widget; cheap, so call it whenever free space may have changed. */
        fun refresh(context: Context, info: StorageInfo) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, StorageWidget::class.java))
            if (ids.isEmpty()) return
            ids.forEach { manager.updateAppWidget(it, views(context, info)) }
        }

        private fun views(context: Context, info: StorageInfo): RemoteViews {
            val usedPercent = if (info.totalBytes > 0) (info.usedBytes * 100 / info.totalBytes).toInt() else 0
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return RemoteViews(context.packageName, R.layout.widget_storage).apply {
                setTextViewText(R.id.widget_free, "${Format.bytes(info.freeBytes)} free")
                setTextViewText(R.id.widget_percent, "$usedPercent% used")
                setProgressBar(R.id.widget_bar, 100, usedPercent, false)
                setTextViewText(
                    R.id.widget_hint,
                    if (info.totalBytes > 0 && StorageAlertPolicy.freePercent(info) < 10) "Almost full · tap to clean up"
                    else "of ${Format.bytes(info.totalBytes)} · tap to open",
                )
                setOnClickPendingIntent(R.id.widget_root, open)
            }
        }
    }
}

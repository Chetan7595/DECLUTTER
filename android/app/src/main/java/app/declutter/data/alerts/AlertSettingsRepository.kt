package app.declutter.data.alerts

import android.content.SharedPreferences
import androidx.core.content.edit
import app.declutter.domain.model.AlertMemory
import app.declutter.domain.model.AlertSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Alert settings and the times alerts were last shown, kept in SharedPreferences. */
class AlertSettingsRepository(private val prefs: SharedPreferences) {

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AlertSettings> = _settings.asStateFlow()

    fun update(transform: (AlertSettings) -> AlertSettings) {
        val old = _settings.value
        val new = transform(old).let { s ->
            s.copy(thresholdPercent = s.thresholdPercent.coerceIn(1, 50))
        }
        prefs.edit {
            putBoolean(KEY_LOW, new.lowStorage)
            putInt(KEY_THRESHOLD, new.thresholdPercent)
            putBoolean(KEY_WEEKLY, new.weeklyReminder)
            // Turning the reminder on starts the week now instead of scanning straight away.
            if (new.weeklyReminder && !old.weeklyReminder) putLong(KEY_REMINDER_AT, System.currentTimeMillis())
        }
        _settings.value = new
    }

    fun memory(): AlertMemory = AlertMemory(
        lowAlertAt = prefs.getLong(KEY_LOW_AT, 0),
        reminderAt = prefs.getLong(KEY_REMINDER_AT, 0),
    )

    fun rememberLowAlert(at: Long) = prefs.edit { putLong(KEY_LOW_AT, at) }

    fun rememberReminder(at: Long) = prefs.edit { putLong(KEY_REMINDER_AT, at) }

    private fun readSettings() = AlertSettings(
        lowStorage = prefs.getBoolean(KEY_LOW, true),
        thresholdPercent = prefs.getInt(KEY_THRESHOLD, AlertSettings().thresholdPercent),
        weeklyReminder = prefs.getBoolean(KEY_WEEKLY, false),
    )

    companion object {
        const val PREFS_NAME = "alerts"
        private const val KEY_LOW = "low_storage"
        private const val KEY_THRESHOLD = "threshold_percent"
        private const val KEY_WEEKLY = "weekly_reminder"
        private const val KEY_LOW_AT = "low_alert_at"
        private const val KEY_REMINDER_AT = "reminder_at"
    }
}

package app.declutter.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.alerts.AlertScheduler
import app.declutter.data.alerts.AlertSettingsRepository
import app.declutter.data.alerts.StorageNotifier
import app.declutter.data.settings.AppearanceRepository
import app.declutter.data.storage.StorageInfoProvider
import app.declutter.domain.model.AlertSettings
import app.declutter.domain.model.StorageAlertPolicy
import app.declutter.domain.model.StorageInfo
import app.declutter.domain.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SettingsUiState(
    val settings: AlertSettings = AlertSettings(),
    val storage: StorageInfo? = null,
    val notificationsAllowed: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
) {
    val freePercent: Int? get() = storage?.let(StorageAlertPolicy::freePercent)
    val isLowNow: Boolean get() = storage?.let { StorageAlertPolicy.isLow(it, settings.thresholdPercent) } ?: false
}

class SettingsViewModel(
    private val repository: AlertSettingsRepository,
    private val storageInfo: StorageInfoProvider,
    private val notifier: StorageNotifier,
    private val appearance: AppearanceRepository,
    /** Re-schedules background work; the app passes [AlertScheduler.sync]. */
    private val schedule: (AlertSettings) -> Unit,
) : ViewModel() {

    private val storage = MutableStateFlow<StorageInfo?>(null)
    private val notificationsAllowed = MutableStateFlow(true)

    val uiState: StateFlow<SettingsUiState> = combine(repository.settings, storage, notificationsAllowed, appearance.theme, ::SettingsUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refresh()
    }

    /** Called on start and when the user comes back from the system notification settings. */
    fun refresh() {
        storage.value = storageInfo.read()
        notificationsAllowed.value = notifier.canNotify()
    }

    fun setTheme(mode: ThemeMode) = appearance.setTheme(mode)

    fun setLowStorage(enabled: Boolean) = change { it.copy(lowStorage = enabled) }

    fun setThreshold(percent: Int) = change { it.copy(thresholdPercent = percent) }

    fun setWeeklyReminder(enabled: Boolean) = change { it.copy(weeklyReminder = enabled) }

    private fun change(transform: (AlertSettings) -> AlertSettings) {
        repository.update(transform)
        schedule(repository.settings.value)
    }
}

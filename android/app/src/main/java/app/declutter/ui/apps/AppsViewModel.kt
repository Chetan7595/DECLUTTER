package app.declutter.ui.apps

import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.apps.AppStorageRepository
import app.declutter.domain.model.AppSort
import app.declutter.domain.model.AppStorage
import app.declutter.domain.model.AppStorageReport
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppsUiState(
    /** Null until checked. */
    val hasAccess: Boolean? = null,
    val loading: Boolean = false,
    val report: AppStorageReport? = null,
    val sort: AppSort = AppSort.TOTAL,
) {
    val apps: List<AppStorage> get() = report?.sorted(sort).orEmpty()
}

class AppsViewModel(private val repository: AppStorageRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(AppsUiState())
    val uiState: StateFlow<AppsUiState> = _uiState.asStateFlow()

    private var job: Job? = null

    /**
     * Called whenever the screen is shown, including after the user comes back
     * from system settings: usage access may have been turned on, or a cache cleared.
     */
    fun refresh() {
        val access = repository.hasUsageAccess()
        _uiState.update { it.copy(hasAccess = access) }
        if (!access || job?.isActive == true) return
        job = viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            try {
                val report = repository.load()
                _uiState.update { it.copy(report = report) }
            } finally {
                _uiState.update { it.copy(loading = false) }
            }
        }
    }

    fun setSort(sort: AppSort) = _uiState.update { it.copy(sort = sort) }

    fun icon(packageName: String): Drawable? = repository.icon(packageName)

    fun usageAccessSettings(): Intent = repository.usageAccessSettings()

    fun appSettings(packageName: String): Intent = repository.appSettings(packageName)
}

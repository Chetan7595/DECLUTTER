package app.declutter.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.history.HistoryRepository
import app.declutter.domain.model.HistoryEntry
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HistoryUiState(val entries: List<HistoryEntry> = emptyList()) {
    /** Space freed by clean-ups (restores excluded). */
    val totalFreed: Long get() = entries.filter { !it.action.startsWith("Restored") }.sumOf { it.bytes }
}

class HistoryViewModel(historyRepository: HistoryRepository) : ViewModel() {
    val uiState: StateFlow<HistoryUiState> = historyRepository.entries
        .map { HistoryUiState(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())
}

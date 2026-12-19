package app.declutter.ui.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.history.HistoryRepository
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.StorageInfo
import app.declutter.domain.model.TrashEntry
import app.declutter.domain.usecase.EmptyTrashUseCase
import app.declutter.util.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TrashUiState(
    val entries: List<TrashEntry> = emptyList(),
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val message: String? = null,
) {
    val totalBytes: Long get() = entries.sumOf { it.size }
    val selectedBytes: Long get() = entries.filter { it.id in selected }.sumOf { it.size }
}

private data class Local(val selected: Set<String> = emptySet(), val busy: Boolean = false, val message: String? = null)

class TrashViewModel(
    private val trashRepository: TrashRepository,
    private val emptyTrash: EmptyTrashUseCase,
    private val historyRepository: HistoryRepository,
    /** Reads free space after a change; also updates the trend and widget. */
    private val onStorageChanged: suspend () -> StorageInfo = { StorageInfo(0, 0) },
) : ViewModel() {

    private val local = MutableStateFlow(Local())

    val uiState: StateFlow<TrashUiState> = combine(trashRepository.entries, local) { entries, local ->
        val ids = entries.mapTo(HashSet()) { it.id }
        TrashUiState(entries, local.selected.filterTo(HashSet()) { it in ids }, local.busy, local.message)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashUiState())

    init {
        viewModelScope.launch { trashRepository.load() }
    }

    fun toggle(id: String) = local.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    fun selectAll() = local.update { it.copy(selected = uiState.value.entries.mapTo(HashSet()) { e -> e.id }) }

    fun clearSelection() = local.update { it.copy(selected = emptySet()) }

    fun restoreSelected() = run("Restored") {
        val result = trashRepository.restore(it)
        historyRepository.record("Restored from trash", result, toTrash = false)
        result
    }

    fun deleteSelected() = run("Deleted") { emptyTrash(it) }

    fun emptyAll() = run("Deleted") { emptyTrash(null) }

    private fun run(verb: String, block: suspend (Set<String>) -> app.declutter.domain.model.CleanResult) {
        if (local.value.busy) return
        val ids = uiState.value.selected
        viewModelScope.launch {
            local.update { it.copy(busy = true) }
            val r = block(ids)
            val freeNow = if (verb == "Deleted" && r.removed > 0) onStorageChanged().freeBytes else null
            local.update {
                it.copy(
                    busy = false,
                    selected = emptySet(),
                    message = "$verb ${Format.plural(r.removed, "item")}" +
                        (if (r.failed > 0) ", ${r.failed} failed" else "") +
                        (freeNow?.let { f -> " · ${Format.bytes(f)} free now" } ?: ""),
                )
            }
        }
    }

    fun messageShown() = local.update { it.copy(message = null) }
}

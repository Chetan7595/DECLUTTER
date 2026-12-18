package app.declutter.ui.cleanup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.junk.JunkRepository
import app.declutter.data.storage.ScanRepository
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.JunkCategory
import app.declutter.domain.model.JunkType
import app.declutter.domain.usecase.CleanJunkUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CleanupUiState(
    val loading: Boolean = true,
    val categories: List<JunkCategory> = emptyList(),
    val selected: Set<JunkType> = emptySet(),
    val cleaning: Boolean = false,
    val lastResult: CleanResult? = null,
    val trashBytes: Long = 0,
) {
    val selectedBytes: Long get() = categories.filter { it.type in selected }.sumOf { it.size }
    val selectedItems: Long get() = categories.filter { it.type in selected }.sumOf { it.items }
}

class CleanupViewModel(
    private val junkRepository: JunkRepository,
    private val cleanJunk: CleanJunkUseCase,
    trashRepository: TrashRepository,
    scanRepository: ScanRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CleanupUiState())
    val uiState: StateFlow<CleanupUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            scanRepository.state.map { it.result?.summary }.distinctUntilChanged().collect { refresh() }
        }
        viewModelScope.launch {
            trashRepository.entries.collect { entries -> _uiState.update { it.copy(trashBytes = entries.sumOf { e -> e.size }) } }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            val categories = junkRepository.findJunk()
            _uiState.update { state ->
                state.copy(
                    loading = false,
                    categories = categories,
                    // Keep the user's choice; pre-select recommended items the first time.
                    selected = if (state.categories.isEmpty()) {
                        categories.filter { it.recommended && it.items > 0 }.map { it.type }.toSet()
                    } else {
                        state.selected.filter { t -> categories.any { it.type == t && it.items > 0 } }.toSet()
                    },
                )
            }
        }
    }

    fun toggle(type: JunkType) = _uiState.update {
        it.copy(selected = if (type in it.selected) it.selected - type else it.selected + type)
    }

    fun clean() {
        val types = _uiState.value.selected
        if (types.isEmpty() || _uiState.value.cleaning) return
        viewModelScope.launch {
            _uiState.update { it.copy(cleaning = true) }
            val result = cleanJunk(types)
            _uiState.update { it.copy(cleaning = false, lastResult = result, selected = emptySet()) }
            refresh()
        }
    }

    fun resultShown() = _uiState.update { it.copy(lastResult = null) }
}

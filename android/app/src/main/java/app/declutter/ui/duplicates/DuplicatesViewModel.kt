package app.declutter.ui.duplicates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.storage.DuplicateFinder
import app.declutter.data.storage.ScanRepository
import app.declutter.data.system.FileOpener
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.ScannedFile
import app.declutter.domain.usecase.MoveToTrashUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DuplicatesUiState(
    val hasScan: Boolean = false,
    val isScanning: Boolean = false,
    val searching: Boolean = false,
    /** 0..1 while searching. */
    val progress: Float = 0f,
    /** Null until the user runs a search. */
    val groups: List<List<ScannedFile>>? = null,
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val lastResult: CleanResult? = null,
) {
    val wastedBytes: Long get() = groups.orEmpty().sumOf { g -> g.first().size * (g.size - 1) }
    val selectedBytes: Long
        get() = groups.orEmpty().flatten().filter { it.path in selected }.sumOf { it.size }
}

class DuplicatesViewModel(
    private val scanRepository: ScanRepository,
    private val finder: DuplicateFinder,
    private val moveToTrash: MoveToTrashUseCase,
    private val fileOpener: FileOpener,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DuplicatesUiState())
    val uiState: StateFlow<DuplicatesUiState> = _uiState.asStateFlow()
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            scanRepository.state.collect { scan ->
                _uiState.update { it.copy(hasScan = scan.result != null, isScanning = scan.isScanning) }
            }
        }
        // A new scan makes old groups stale; files we removed ourselves are dropped from groups instead.
        viewModelScope.launch {
            scanRepository.state.map { it.result?.summary?.finishedAt }.distinctUntilChanged().collect {
                _uiState.update { it.copy(groups = null, selected = emptySet()) }
            }
        }
    }

    fun search() {
        val files = scanRepository.state.value.result?.files ?: return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(searching = true, progress = 0f, groups = null, selected = emptySet()) }
            try {
                val groups = finder.find(files) { done, total ->
                    _uiState.update { it.copy(progress = if (total > 0) done.toFloat() / total else 1f) }
                }
                _uiState.update { it.copy(groups = groups) }
            } finally {
                _uiState.update { it.copy(searching = false) }
            }
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
    }

    fun toggle(path: String) = _uiState.update {
        it.copy(selected = if (path in it.selected) it.selected - path else it.selected + path)
    }

    /** Selects every copy except the oldest in each group: the usual "keep the original". */
    fun selectExtras() = _uiState.update { state ->
        state.copy(
            selected = state.groups.orEmpty()
                .flatMap { group -> group.sortedBy { it.lastModified }.drop(1) }
                .mapTo(HashSet()) { it.path },
        )
    }

    fun clearSelection() = _uiState.update { it.copy(selected = emptySet()) }

    fun open(path: String) {
        fileOpener.open(path)
    }

    fun moveSelectedToTrash() {
        val state = _uiState.value
        if (state.selected.isEmpty() || state.busy) return
        // Never remove every copy of a file: keep at least one per group.
        val safe = state.groups.orEmpty().flatMap { group ->
            val chosen = group.filter { it.path in state.selected }
            if (chosen.size == group.size) chosen.drop(1) else chosen
        }.map { it.path }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true) }
            val result = moveToTrash(safe, "Moved duplicate files to trash")
            val removed = result.removedPaths.toHashSet()
            _uiState.update { s ->
                s.copy(
                    busy = false,
                    lastResult = result,
                    selected = emptySet(),
                    groups = s.groups?.map { g -> g.filter { it.path !in removed } }?.filter { it.size > 1 },
                )
            }
        }
    }

    fun resultShown() = _uiState.update { it.copy(lastResult = null) }
}

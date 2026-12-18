package app.declutter.ui.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.storage.ScanRepository
import app.declutter.data.system.FileOpener
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.FileQuery
import app.declutter.domain.model.ScannedFile
import app.declutter.domain.usecase.MoveToTrashUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Preset filters shown as chips. */
enum class AgeFilter(val label: String, val days: Int?) {
    UNUSED_6M("Unused 6+ months", 182),
    UNUSED_1Y("Unused 1+ year", 365),
    ANY("Any age", null),
}

enum class SizeFilter(val label: String, val bytes: Long) {
    MB_1("1 MB+", 1L shl 20),
    MB_50("50 MB+", 50L shl 20),
    MB_500("500 MB+", 500L shl 20),
}

data class FilesFilters(
    val age: AgeFilter = AgeFilter.UNUSED_6M,
    val size: SizeFilter = SizeFilter.MB_1,
    val category: FileCategory? = null,
    val search: String = "",
)

data class FilesUiState(
    val hasScan: Boolean = false,
    val isScanning: Boolean = false,
    val filters: FilesFilters = FilesFilters(),
    val files: List<ScannedFile> = emptyList(),
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val lastResult: CleanResult? = null,
    val openFailed: Boolean = false,
) {
    val listedBytes: Long get() = files.sumOf { it.size }
    val selectedBytes: Long get() = files.filter { it.path in selected }.sumOf { it.size }
}

private data class LocalState(
    val filters: FilesFilters = FilesFilters(),
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val lastResult: CleanResult? = null,
    val openFailed: Boolean = false,
)

class FilesViewModel(
    scanRepository: ScanRepository,
    private val moveToTrash: MoveToTrashUseCase,
    private val fileOpener: FileOpener,
) : ViewModel() {

    private val local = MutableStateFlow(LocalState())

    val uiState: StateFlow<FilesUiState> = combine(scanRepository.state, local) { scan, local ->
        val f = local.filters
        val files = scan.result?.query(
            FileQuery(minSize = f.size.bytes, unusedDays = f.age.days, category = f.category, search = f.search),
        ).orEmpty()
        val listed = files.mapTo(HashSet()) { it.path }
        FilesUiState(
            hasScan = scan.result != null,
            isScanning = scan.isScanning,
            filters = f,
            files = files,
            selected = local.selected.filterTo(HashSet()) { it in listed },
            busy = local.busy,
            lastResult = local.lastResult,
            openFailed = local.openFailed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilesUiState())

    fun setFilters(filters: FilesFilters) = local.update { it.copy(filters = filters) }

    fun toggle(path: String) = local.update {
        it.copy(selected = if (path in it.selected) it.selected - path else it.selected + path)
    }

    fun selectAll() = local.update { it.copy(selected = uiState.value.files.mapTo(HashSet()) { f -> f.path }) }

    fun clearSelection() = local.update { it.copy(selected = emptySet()) }

    fun open(path: String) {
        if (!fileOpener.open(path)) local.update { it.copy(openFailed = true) }
    }

    fun moveSelectedToTrash() {
        val paths = uiState.value.selected.toList()
        if (paths.isEmpty() || local.value.busy) return
        viewModelScope.launch {
            local.update { it.copy(busy = true) }
            val result = moveToTrash(paths, "Moved large / unused files to trash")
            local.update { it.copy(busy = false, selected = emptySet(), lastResult = result) }
        }
    }

    fun messageShown() = local.update { it.copy(lastResult = null, openFailed = false) }
}

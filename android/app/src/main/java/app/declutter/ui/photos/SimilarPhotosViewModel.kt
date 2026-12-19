package app.declutter.ui.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.photos.PhotoRepository
import app.declutter.data.system.FileOpener
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.PhotoReport
import app.declutter.domain.usecase.MoveToTrashUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PhotoTab { SIMILAR, BLURRY }

data class SimilarPhotosUiState(
    val isAnalyzing: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val report: PhotoReport? = null,
    val tab: PhotoTab = PhotoTab.SIMILAR,
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    val lastResult: CleanResult? = null,
) {
    /** Space freed by keeping only the best photo of every group. */
    val similarExtraBytes: Long get() = report?.similar.orEmpty().sumOf { g -> g.drop(1).sumOf { it.size } }
    val selectedBytes: Long
        get() {
            val r = report ?: return 0
            return (r.similar.flatten() + r.blurry).distinctBy { it.path }.filter { it.path in selected }.sumOf { it.size }
        }
}

class SimilarPhotosViewModel(
    private val repository: PhotoRepository,
    private val moveToTrash: MoveToTrashUseCase,
    private val fileOpener: FileOpener,
) : ViewModel() {

    private val tab = MutableStateFlow(PhotoTab.SIMILAR)
    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val action = MutableStateFlow(false to null as CleanResult?)

    val uiState: StateFlow<SimilarPhotosUiState> = combine(repository.state, tab, selection, action) { repo, t, selected, (busy, result) ->
        SimilarPhotosUiState(
            isAnalyzing = repo.isAnalyzing,
            done = repo.done,
            total = repo.total,
            report = repo.report,
            tab = t,
            selected = selected,
            busy = busy,
            lastResult = result,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SimilarPhotosUiState())

    fun start() {
        selection.value = emptySet()
        repository.start()
    }

    fun stop() = repository.cancel()

    fun setTab(value: PhotoTab) {
        tab.value = value
        selection.value = emptySet()
    }

    fun toggle(path: String) = selection.update { if (path in it) it - path else it + path }

    /** Selects every photo except the suggested best one in each group. */
    fun selectAllButBest() {
        selection.value = repository.state.value.report?.similar.orEmpty()
            .flatMap { it.drop(1) }
            .mapTo(HashSet()) { it.path }
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    fun open(path: String) {
        fileOpener.open(path)
    }

    fun moveSelectedToTrash() {
        val report = repository.state.value.report ?: return
        val selected = selection.value
        if (selected.isEmpty() || action.value.first) return
        // Never remove a whole group of similar photos: keep at least the best one.
        val paths = when (tab.value) {
            PhotoTab.SIMILAR -> report.similar.flatMap { group ->
                val chosen = group.filter { it.path in selected }
                if (chosen.size == group.size) chosen.drop(1) else chosen
            }.map { it.path }
            PhotoTab.BLURRY -> report.blurry.filter { it.path in selected }.map { it.path }
        }
        viewModelScope.launch {
            action.value = true to null
            val result = moveToTrash(
                paths,
                if (tab.value == PhotoTab.SIMILAR) "Moved similar photos to trash" else "Moved blurry photos to trash",
            )
            repository.forget(result.removedPaths)
            selection.value = emptySet()
            action.value = false to result
        }
    }

    fun resultShown() = action.update { it.first to null }
}

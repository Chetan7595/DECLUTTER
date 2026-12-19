package app.declutter.ui.chatmedia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.chat.ChatMediaRepository
import app.declutter.data.system.FileOpener
import app.declutter.domain.model.ChatApp
import app.declutter.domain.model.ChatMediaFile
import app.declutter.domain.model.ChatMediaType
import app.declutter.domain.model.CleanResult
import app.declutter.domain.usecase.MoveToTrashUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ChatSort { BIGGEST, OLDEST }

data class ChatFilters(
    val app: ChatApp? = null,
    val type: ChatMediaType? = null,
    val sort: ChatSort = ChatSort.BIGGEST,
)

data class ChatMediaUiState(
    val isScanning: Boolean = false,
    val hasReport: Boolean = false,
    val totalSize: Long = 0,
    val apps: List<ChatApp> = emptyList(),
    /** Size per type for the current app filter, biggest first. */
    val types: List<Pair<ChatMediaType, Long>> = emptyList(),
    val filters: ChatFilters = ChatFilters(),
    val files: List<ChatMediaFile> = emptyList(),
    val selected: Set<String> = emptySet(),
    val selectedBytes: Long = 0,
    val busy: Boolean = false,
    val lastResult: CleanResult? = null,
)

class ChatMediaViewModel(
    private val repository: ChatMediaRepository,
    private val moveToTrash: MoveToTrashUseCase,
    private val fileOpener: FileOpener,
) : ViewModel() {

    private val filters = MutableStateFlow(ChatFilters())
    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val action = MutableStateFlow(false to null as CleanResult?)

    val uiState: StateFlow<ChatMediaUiState> = combine(repository.state, filters, selection, action) { repo, f, selected, (busy, result) ->
        val all = repo.report?.files.orEmpty()
        val byApp = if (f.app == null) all else all.filter { it.app == f.app }
        val shown = (if (f.type == null) byApp else byApp.filter { it.type == f.type }).let { list ->
            when (f.sort) {
                ChatSort.BIGGEST -> list // already biggest first
                ChatSort.OLDEST -> list.sortedBy { it.lastModified }
            }
        }
        ChatMediaUiState(
            isScanning = repo.isScanning,
            hasReport = repo.report != null,
            totalSize = repo.report?.totalSize ?: 0,
            apps = repo.report?.apps.orEmpty(),
            types = byApp.groupBy { it.type }.map { (type, files) -> type to files.sumOf { it.size } }.sortedByDescending { it.second },
            filters = f,
            files = shown,
            selected = selected,
            selectedBytes = all.filter { it.path in selected }.sumOf { it.size },
            busy = busy,
            lastResult = result,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatMediaUiState())

    init {
        if (repository.state.value.report == null) repository.startScan()
    }

    fun rescan() {
        selection.value = emptySet()
        repository.startScan()
    }

    fun setApp(app: ChatApp?) = filters.update { it.copy(app = app, type = null) }

    fun setType(type: ChatMediaType?) = filters.update { it.copy(type = type) }

    fun setSort(sort: ChatSort) = filters.update { it.copy(sort = sort) }

    fun toggle(path: String) = selection.update { if (path in it) it - path else it + path }

    /** Selects the files on screen that are older than [days] days. */
    fun selectOlderThan(days: Int, now: Long = System.currentTimeMillis()) {
        val cutoff = now - days * DAY_MS
        selection.value = uiState.value.files.filter { it.lastModified < cutoff }.mapTo(HashSet()) { it.path }
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    fun open(path: String) {
        fileOpener.open(path)
    }

    fun moveSelectedToTrash() {
        val paths = selection.value.toList()
        if (paths.isEmpty() || action.value.first) return
        viewModelScope.launch {
            action.value = true to null
            val result = moveToTrash(paths, "Moved chat media to trash")
            repository.forget(result.removedPaths)
            selection.value = emptySet()
            action.value = false to result
        }
    }

    fun resultShown() = action.update { it.first to null }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}

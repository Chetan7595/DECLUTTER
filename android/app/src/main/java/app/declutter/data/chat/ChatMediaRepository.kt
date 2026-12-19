package app.declutter.data.chat

import app.declutter.domain.model.ChatMediaReport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ChatMediaState(
    val isScanning: Boolean = false,
    val report: ChatMediaReport? = null,
)

/** Keeps the latest chat-media scan so Home and the Chat media screen share it. */
class ChatMediaRepository(
    private val scanner: ChatMediaScanner,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(ChatMediaState())
    val state: StateFlow<ChatMediaState> = _state.asStateFlow()

    private var job: Job? = null

    fun startScan() {
        if (job?.isActive == true) return
        job = scope.launch(ioDispatcher) {
            _state.update { it.copy(isScanning = true) }
            try {
                val report = scanner.scan(isCancelled = { !isActive })
                if (isActive) _state.update { it.copy(report = report) }
            } finally {
                _state.update { it.copy(isScanning = false) }
            }
        }
    }

    /** Drops files that were moved to the trash. */
    fun forget(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val gone = paths.toHashSet()
        _state.update { s -> s.copy(report = s.report?.let { r -> r.copy(files = r.files.filter { it.path !in gone }) }) }
    }
}

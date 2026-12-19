package app.declutter.data.storage

import app.declutter.domain.model.ScanProgress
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
import java.io.File

data class ScanState(
    val isScanning: Boolean = false,
    val progress: ScanProgress? = null,
    /** Result of the last finished scan; kept while a new scan runs. */
    val result: ScanResult? = null,
)

/**
 * Owns the latest scan. Runs in the application scope so a scan keeps going
 * when the user switches screens.
 */
class ScanRepository(
    private val root: File,
    private val scanner: StorageScanner,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var job: Job? = null

    fun startScan() {
        if (job?.isActive == true) return
        job = scope.launch(ioDispatcher) {
            _state.update { it.copy(isScanning = true, progress = ScanProgress(0, 0, 0, root.absolutePath)) }
            try {
                val result = scanner.scan(
                    root = root,
                    isCancelled = { !isActive },
                    onProgress = { progress -> _state.update { it.copy(progress = progress) } },
                )
                _state.update { it.copy(result = result) }
            } finally {
                _state.update { it.copy(isScanning = false, progress = null) }
            }
        }
    }

    /** Scans (or joins the scan already running) and returns the result. */
    suspend fun scanAndWait(): ScanResult? {
        startScan()
        job?.join()
        return _state.value.result
    }

    fun cancelScan() {
        job?.cancel()
    }

    /** Drop files that were moved or deleted so every screen updates at once. */
    fun forget(paths: Collection<String>) {
        if (paths.isEmpty()) return
        _state.update { state -> state.copy(result = state.result?.withoutFiles(paths)) }
    }
}

package app.declutter.ui.spacemap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.storage.ScanRepository
import app.declutter.domain.model.FolderView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SpaceMapUiState(
    val hasScan: Boolean = false,
    val isScanning: Boolean = false,
    val folder: FolderView? = null,
)

class SpaceMapViewModel(scanRepository: ScanRepository) : ViewModel() {

    /** Folder being shown; null means the storage root. */
    private val currentPath = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SpaceMapUiState> = combine(scanRepository.state, currentPath) { scan, path ->
        val result = scan.result
        SpaceMapUiState(
            hasScan = result != null,
            isScanning = scan.isScanning,
            // Fall back to the root if the folder vanished after a rescan.
            folder = result?.let { it.folderView(path) ?: it.folderView() },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpaceMapUiState())

    fun open(path: String) {
        currentPath.value = path
    }

    /** Returns false when already at the root, so the screen can let Back leave. */
    fun up(): Boolean {
        val parent = uiState.value.folder?.parentPath ?: return false
        currentPath.value = parent
        return true
    }
}

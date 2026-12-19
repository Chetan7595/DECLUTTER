package app.declutter.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.declutter.data.chat.ChatMediaRepository
import app.declutter.data.junk.JunkRepository
import app.declutter.data.photos.PhotoRepository
import app.declutter.data.storage.ScanRepository
import app.declutter.data.storage.StorageInfoProvider
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.FolderView
import app.declutter.domain.model.ScanProgress
import app.declutter.domain.model.ScanSummary
import app.declutter.domain.model.StorageAlertPolicy
import app.declutter.domain.model.StorageInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val storage: StorageInfo = StorageInfo(0, 0),
    val isScanning: Boolean = false,
    val progress: ScanProgress? = null,
    val summary: ScanSummary? = null,
    val topFolders: FolderView? = null,
    /** Junk that can be removed right away; null while it's being measured. */
    val junkBytes: Long? = null,
    val trashBytes: Long = 0,
    val trashItems: Int = 0,
    /** Null until chat media has been scanned. */
    val chatMediaBytes: Long? = null,
    /** Null until photos have been checked. */
    val similarPhotoGroups: Int? = null,
    val similarExtraBytes: Long = 0,
) {
    /** Junk plus old files. Old APKs are in both, so they are counted once. */
    val freeableBytes: Long
        get() = StorageAlertPolicy.freeableBytes(junkBytes ?: 0, summary)
}

class HomeViewModel(
    private val scanRepository: ScanRepository,
    private val storageInfo: StorageInfoProvider,
    private val junkRepository: JunkRepository,
    trashRepository: TrashRepository,
    chatMediaRepository: ChatMediaRepository,
    photoRepository: PhotoRepository,
) : ViewModel() {

    private val storage = MutableStateFlow(storageInfo.read())
    private val junkBytes = MutableStateFlow<Long?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        scanRepository.state,
        storage,
        junkBytes,
        trashRepository.entries,
        combine(chatMediaRepository.state, photoRepository.state, ::Pair),
    ) { scan, storage, junk, trash, (chat, photos) ->
        HomeUiState(
            storage = storage,
            isScanning = scan.isScanning,
            progress = scan.progress,
            summary = scan.result?.summary,
            topFolders = scan.result?.folderView(),
            junkBytes = junk,
            trashBytes = trash.sumOf { it.size },
            trashItems = trash.size,
            chatMediaBytes = chat.report?.totalSize,
            similarPhotoGroups = photos.report?.similar?.size,
            similarExtraBytes = photos.report?.similar.orEmpty().sumOf { g -> g.drop(1).sumOf { it.size } },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        // Re-measure junk and free space whenever a scan finishes or files are removed.
        viewModelScope.launch {
            scanRepository.state
                .map { it.result?.summary }
                .distinctUntilChanged()
                .collect { refresh() }
        }
    }

    fun startScan() = scanRepository.startScan()

    fun cancelScan() = scanRepository.cancelScan()

    fun refresh() {
        viewModelScope.launch {
            storage.value = storageInfo.read()
            junkBytes.value = junkRepository.findJunk().sumOf { it.size }
        }
    }
}

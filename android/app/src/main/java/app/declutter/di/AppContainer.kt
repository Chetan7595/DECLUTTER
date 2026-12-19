package app.declutter.di

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import app.declutter.data.alerts.AlertSettingsRepository
import app.declutter.data.alerts.StorageNotifier
import app.declutter.data.apps.AppStorageRepository
import app.declutter.data.chat.ChatMediaRepository
import app.declutter.data.chat.ChatMediaScanner
import app.declutter.data.history.HistoryRepository
import app.declutter.data.junk.JunkRepository
import app.declutter.data.link.LinkIdentity
import app.declutter.data.link.PhoneLinkServer
import app.declutter.data.link.PhoneMedia
import app.declutter.data.photos.BitmapPhotoDecoder
import app.declutter.data.photos.PhotoAnalyzer
import app.declutter.data.photos.PhotoRepository
import app.declutter.data.settings.AppearanceRepository
import app.declutter.data.storage.DuplicateFinder
import app.declutter.data.storage.SafetyRules
import app.declutter.data.storage.ScanRepository
import app.declutter.data.storage.StorageHistoryRepository
import app.declutter.data.storage.StorageInfoProvider
import app.declutter.data.storage.StorageScanner
import app.declutter.data.system.FileOpener
import app.declutter.BuildConfig
import app.declutter.data.update.UpdateRepository
import app.declutter.data.trash.MediaNotifier
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.StorageInfo
import app.declutter.domain.usecase.CleanJunkUseCase
import app.declutter.domain.usecase.EmptyTrashUseCase
import app.declutter.domain.usecase.MoveToTrashUseCase
import app.declutter.widget.StorageWidget
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection: builds every repository once for the whole app.
 * See https://developer.android.com/training/dependency-injection/manual
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Lives as long as the app process; long work (scans) runs here. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Suppress("DEPRECATION") // still the documented root of shared storage for file managers
    private val storageRoot: File = Environment.getExternalStorageDirectory()
    private val trashDir = File(storageRoot, TrashRepository.DIR_NAME)

    private val safetyRules = SafetyRules(storageRoot, trashDir)

    private val mediaNotifier = MediaNotifier { paths ->
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(appContext, paths.toTypedArray(), null, null)
    }

    val storageInfo = StorageInfoProvider(storageRoot)
    val scanRepository = ScanRepository(storageRoot, StorageScanner(safetyRules), applicationScope)
    val trashRepository = TrashRepository(trashDir, safetyRules, mediaNotifier)
    val historyRepository = HistoryRepository(File(appContext.filesDir, "history.json"))
    val junkRepository = JunkRepository(storageRoot, safetyRules, scanRepository, trashRepository)
    val duplicateFinder = DuplicateFinder(cacheFile = File(appContext.cacheDir, "file-hashes.json"))
    val fileOpener = FileOpener(appContext)
    val appStorage = AppStorageRepository(appContext)
    val chatMediaRepository = ChatMediaRepository(ChatMediaScanner(storageRoot, safetyRules), applicationScope)
    val photoRepository = PhotoRepository(
        PhotoAnalyzer(storageRoot, safetyRules, BitmapPhotoDecoder(), File(appContext.cacheDir, "photo-signatures.json")),
        applicationScope,
    )

    val alertSettings = AlertSettingsRepository(
        appContext.getSharedPreferences(AlertSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE),
    )
    val storageNotifier = StorageNotifier(appContext)
    val storageHistory = StorageHistoryRepository(File(appContext.filesDir, "storage-history.json"))
    val appearance = AppearanceRepository(
        appContext.getSharedPreferences(AppearanceRepository.PREFS_NAME, Context.MODE_PRIVATE),
    )
    val updates = UpdateRepository(
        appContext.getSharedPreferences(UpdateRepository.PREFS_NAME, Context.MODE_PRIVATE),
        BuildConfig.VERSION_NAME,
    )

    /**
     * Free space may have changed: reads it, keeps it as today's point of the
     * trend and redraws the home-screen widget.
     */
    suspend fun onStorageChanged(): StorageInfo {
        val info = storageInfo.read()
        storageHistory.record(info)
        StorageWidget.refresh(appContext, info)
        return info
    }

    val moveToTrash = MoveToTrashUseCase(trashRepository, scanRepository, historyRepository)
    val phoneLink = PhoneLinkServer(appContext, LinkIdentity(), PhoneMedia(appContext), storageInfo::read) { paths, action ->
        moveToTrash(paths, action)
    }
    val cleanJunk = CleanJunkUseCase(junkRepository, historyRepository)
    val emptyTrash = EmptyTrashUseCase(trashRepository, historyRepository)
}

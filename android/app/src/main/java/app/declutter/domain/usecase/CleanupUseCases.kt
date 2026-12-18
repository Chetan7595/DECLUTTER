package app.declutter.domain.usecase

import app.declutter.data.history.HistoryRepository
import app.declutter.data.junk.JunkRepository
import app.declutter.data.storage.ScanRepository
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.JunkType

/** Moves user files to Declutter's trash, updates the scan and logs it in History. */
class MoveToTrashUseCase(
    private val trash: TrashRepository,
    private val scan: ScanRepository,
    private val history: HistoryRepository,
) {
    suspend operator fun invoke(paths: List<String>, action: String): CleanResult {
        val result = trash.moveToTrash(paths)
        scan.forget(result.removedPaths)
        history.record(action, result, toTrash = true)
        return result
    }
}

/** Cleans the chosen junk categories and logs it in History. */
class CleanJunkUseCase(
    private val junk: JunkRepository,
    private val history: HistoryRepository,
) {
    suspend operator fun invoke(types: Set<JunkType>): CleanResult {
        val result = junk.clean(types)
        history.record("Junk clean-up", result, toTrash = JunkType.OLD_APKS in types)
        return result
    }
}

/** Permanently deletes trash items (all of them when [ids] is null) and logs it. */
class EmptyTrashUseCase(
    private val trash: TrashRepository,
    private val history: HistoryRepository,
) {
    suspend operator fun invoke(ids: Set<String>? = null): CleanResult {
        val result = trash.deletePermanently(ids)
        history.record(if (ids == null) "Emptied the trash" else "Deleted from trash", result, toTrash = false)
        return result
    }
}

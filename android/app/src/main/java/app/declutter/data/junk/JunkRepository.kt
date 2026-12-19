package app.declutter.data.junk

import app.declutter.data.storage.ScanRepository
import app.declutter.data.storage.SafetyRules
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.JunkCategory
import app.declutter.domain.model.JunkType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Junk that Android lets an app clean. Since Android 11, apps cannot clear
 * other apps' caches; the Junk screen links to system storage settings for that.
 */
class JunkRepository(
    private val storageRoot: File,
    private val rules: SafetyRules,
    private val scanRepository: ScanRepository,
    private val trashRepository: TrashRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun findJunk(): List<JunkCategory> = withContext(ioDispatcher) {
        val scan = scanRepository.state.value.result
        val thumbnails = thumbnailFiles()
        val apks = scan?.files.orEmpty().filter { it.category == FileCategory.APKS }
        val emptyFolders = scan?.emptyFolders.orEmpty()
        listOf(
            JunkCategory(
                type = JunkType.THUMBNAILS,
                title = "Thumbnail cache",
                description = "Small preview images the gallery keeps. Android rebuilds them when needed.",
                size = thumbnails.sumOf { it.length() },
                items = thumbnails.size.toLong(),
                movesToTrash = false,
                recommended = true,
                needsScan = false,
            ),
            JunkCategory(
                type = JunkType.OLD_APKS,
                title = "App installer files (APK)",
                description = "Downloaded installer files. Apps you installed from them keep working.",
                size = apks.sumOf { it.size },
                items = apks.size.toLong(),
                movesToTrash = true,
                recommended = false,
                needsScan = scan == null,
            ),
            JunkCategory(
                type = JunkType.EMPTY_FOLDERS,
                title = "Empty folders",
                description = "Folders with nothing inside, often left behind by uninstalled apps.",
                size = 0,
                items = emptyFolders.size.toLong(),
                movesToTrash = false,
                recommended = true,
                needsScan = scan == null,
            ),
        )
    }

    /** Cleans the chosen categories. APKs go to the trash; the rest is deleted. */
    suspend fun clean(types: Set<JunkType>): CleanResult = withContext(ioDispatcher) {
        var result = CleanResult()
        if (JunkType.THUMBNAILS in types) {
            result += deleteFiles(thumbnailFiles())
        }
        if (JunkType.OLD_APKS in types) {
            val apks = scanRepository.state.value.result?.files.orEmpty()
                .filter { it.category == FileCategory.APKS }
                .map { it.path }
            result += trashRepository.moveToTrash(apks)
        }
        if (JunkType.EMPTY_FOLDERS in types) {
            result += deleteEmptyFolders(scanRepository.state.value.result?.emptyFolders.orEmpty())
        }
        scanRepository.forget(result.removedPaths)
        result
    }

    private fun thumbnailFiles(): List<File> =
        THUMBNAIL_DIRS.map { File(storageRoot, it) }
            .filter { it.isDirectory && !rules.isProtected(it) }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile }.toList() }

    private fun deleteFiles(files: List<File>): CleanResult {
        var removed = 0
        var failed = 0
        var freed = 0L
        for (file in files) {
            val size = file.length()
            if (file.delete()) {
                removed++
                freed += size
            } else {
                failed++
            }
        }
        return CleanResult(removed, failed, freed)
    }

    /** Deepest first, and only if a folder is still empty right now. */
    private fun deleteEmptyFolders(paths: List<String>): CleanResult {
        var removed = 0
        var failed = 0
        for (path in paths) {
            val dir = File(path)
            if (!rules.isRemovableFolder(dir) || !dir.isDirectory) continue
            if (dir.listFiles()?.isEmpty() == true && dir.delete()) removed++ else failed++
        }
        return CleanResult(removed = removed, failed = failed)
    }

    private companion object {
        val THUMBNAIL_DIRS = listOf("DCIM/.thumbnails", "Pictures/.thumbnails", "Movies/.thumbnails", "Music/.thumbnails")
    }
}

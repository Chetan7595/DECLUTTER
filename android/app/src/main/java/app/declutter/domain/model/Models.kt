package app.declutter.domain.model

import kotlinx.serialization.Serializable

/** A file big enough (1 MB or more) to be worth showing in clean-up lists. */
data class ScannedFile(
    val path: String,
    val name: String,
    val size: Long,
    /** Last modified time, epoch milliseconds. */
    val lastModified: Long,
    val category: FileCategory,
) {
    val folder: String get() = path.substringBeforeLast('/', missingDelimiterValue = "")
}

/** Live counters while a scan is running. */
data class ScanProgress(
    val files: Long,
    val bytes: Long,
    val folders: Long,
    val currentPath: String,
)

data class CategoryStat(
    val category: FileCategory,
    val size: Long,
    val files: Long,
)

data class ScanSummary(
    val rootPath: String,
    val totalSize: Long,
    val totalFiles: Long,
    val totalFolders: Long,
    /** Folders Android did not let us read, such as Android/data. */
    val skippedFolders: Long,
    val durationMs: Long,
    val finishedAt: Long,
    val categories: List<CategoryStat>,
    /** Files of 1 MB+ not changed for 6 months or more. */
    val unusedSize: Long,
    val unusedFiles: Long,
    /** Part of [unusedSize] that is APK installers, which the Junk screen also counts. */
    val unusedApkSize: Long = 0,
    val cancelled: Boolean,
)

/** One row in the space map: a sub-folder, or the loose files of the current folder. */
data class FolderEntry(
    val name: String,
    val path: String,
    val size: Long,
    val files: Long,
    val isFolder: Boolean,
)

data class FolderView(
    val path: String,
    val name: String,
    val size: Long,
    val files: Long,
    val parentPath: String?,
    val entries: List<FolderEntry>,
)

/** Filters for the "Large & unused files" list. */
data class FileQuery(
    val minSize: Long,
    /** Only files not changed for at least this many days; null means any age. */
    val unusedDays: Int? = null,
    val category: FileCategory? = null,
    val search: String = "",
    val limit: Int = 500,
)

enum class JunkType { THUMBNAILS, OLD_APKS, EMPTY_FOLDERS }

data class JunkCategory(
    val type: JunkType,
    val title: String,
    val description: String,
    val size: Long,
    val items: Long,
    /** True: items go to Declutter's trash. False: deleted directly (they are rebuilt automatically). */
    val movesToTrash: Boolean,
    val recommended: Boolean,
    /** True when this category needs a storage scan before it can be measured. */
    val needsScan: Boolean,
)

data class CleanResult(
    val removed: Int = 0,
    val failed: Int = 0,
    val freedBytes: Long = 0,
    val removedPaths: List<String> = emptyList(),
) {
    operator fun plus(other: CleanResult) = CleanResult(
        removed = removed + other.removed,
        failed = failed + other.failed,
        freedBytes = freedBytes + other.freedBytes,
        removedPaths = removedPaths + other.removedPaths,
    )
}

/** A file sitting in Declutter's trash, restorable until it expires. */
@Serializable
data class TrashEntry(
    val id: String,
    val originalPath: String,
    val storedName: String,
    val size: Long,
    val trashedAt: Long,
) {
    val name: String get() = originalPath.substringAfterLast('/')
}

/** One clean-up action, shown on the History screen. */
@Serializable
data class HistoryEntry(
    val time: Long,
    val action: String,
    val files: Int,
    val bytes: Long,
    val failed: Int,
    val toTrash: Boolean,
)

data class StorageInfo(
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

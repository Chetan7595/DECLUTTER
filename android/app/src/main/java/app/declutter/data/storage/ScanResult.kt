package app.declutter.data.storage

import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.FileQuery
import app.declutter.domain.model.FolderEntry
import app.declutter.domain.model.FolderView
import app.declutter.domain.model.ScanSummary
import app.declutter.domain.model.ScannedFile

/** A folder in the scanned tree. Sizes include everything below it. */
data class DirNode(
    val path: String,
    val parent: Int,
    val children: IntArray,
    val ownSize: Long,
    val ownFiles: Long,
    val totalSize: Long,
    val totalFiles: Long,
) {
    val name: String get() = path.substringAfterLast('/')

    // IntArray needs explicit equality for a data class.
    override fun equals(other: Any?): Boolean =
        other is DirNode && path == other.path && totalSize == other.totalSize && totalFiles == other.totalFiles

    override fun hashCode(): Int = path.hashCode()
}

/**
 * Everything one scan found. Immutable: removing files returns a new result
 * through [withoutFiles], so screens never see a half-updated tree.
 */
class ScanResult(
    val summary: ScanSummary,
    /** Every folder; a folder always comes after its parent. */
    internal val dirs: List<DirNode>,
    /** Files of 1 MB or more that the user may clean up, biggest first. */
    val files: List<ScannedFile>,
    /** Folders with no files anywhere inside, deepest first. */
    val emptyFolders: List<String>,
) {
    private val indexByPath: Map<String, Int> by lazy {
        HashMap<String, Int>(dirs.size * 2).apply { dirs.forEachIndexed { i, d -> put(d.path, i) } }
    }

    /** Contents of [path] (or of the scanned root when null), biggest first. */
    fun folderView(path: String? = null): FolderView? {
        val index = if (path == null) 0 else indexByPath[path] ?: return null
        val dir = dirs.getOrNull(index) ?: return null
        val entries = buildList {
            dir.children.forEach { c ->
                val child = dirs[c]
                if (child.totalSize > 0) {
                    add(FolderEntry(child.name, child.path, child.totalSize, child.totalFiles, isFolder = true))
                }
            }
            if (dir.ownSize > 0) {
                add(FolderEntry(LOOSE_FILES_LABEL, dir.path, dir.ownSize, dir.ownFiles, isFolder = false))
            }
        }.sortedByDescending { it.size }
        return FolderView(
            path = dir.path,
            name = if (dir.parent < 0) "Internal storage" else dir.name,
            size = dir.totalSize,
            files = dir.totalFiles,
            parentPath = dirs.getOrNull(dir.parent)?.path,
            entries = entries,
        )
    }

    fun query(query: FileQuery, now: Long = System.currentTimeMillis()): List<ScannedFile> {
        val cutoff = query.unusedDays?.let { now - it * DAY_MS }
        val search = query.search.trim().lowercase()
        return files.asSequence()
            .filter { it.size >= query.minSize }
            .filter { cutoff == null || it.lastModified < cutoff }
            .filter { query.category == null || it.category == query.category }
            .filter { search.isEmpty() || it.path.lowercase().contains(search) }
            .take(query.limit)
            .toList()
    }

    /** A copy with [removedPaths] taken out and every folder total adjusted. */
    fun withoutFiles(removedPaths: Collection<String>, now: Long = System.currentTimeMillis()): ScanResult {
        if (removedPaths.isEmpty()) return this
        val removedSet = removedPaths.toHashSet()
        val removed = files.filter { it.path in removedSet }
        if (removed.isEmpty()) return this

        val newDirs = dirs.toMutableList()
        val categories = summary.categories.associateBy { it.category }.toMutableMap()
        for (file in removed) {
            var index = indexByPath[file.folder] ?: continue
            newDirs[index] = newDirs[index].let { it.copy(ownSize = it.ownSize - file.size, ownFiles = it.ownFiles - 1) }
            while (index >= 0) {
                val d = newDirs[index]
                newDirs[index] = d.copy(totalSize = d.totalSize - file.size, totalFiles = d.totalFiles - 1)
                index = d.parent
            }
            categories[file.category]?.let {
                categories[file.category] = it.copy(size = it.size - file.size, files = it.files - 1)
            }
        }
        val remaining = files.filter { it.path !in removedSet }
        val unusedCutoff = now - UNUSED_DAYS * DAY_MS
        val unused = remaining.filter { it.lastModified < unusedCutoff }
        val newSummary = summary.copy(
            totalSize = summary.totalSize - removed.sumOf { it.size },
            totalFiles = summary.totalFiles - removed.size,
            categories = summary.categories.map { categories[it.category] ?: it },
            unusedSize = unused.sumOf { it.size },
            unusedFiles = unused.size.toLong(),
            unusedApkSize = unused.filter { it.category == FileCategory.APKS }.sumOf { it.size },
        )
        return ScanResult(newSummary, newDirs, remaining, emptyFolders)
    }

    companion object {
        const val LOOSE_FILES_LABEL = "Files in this folder"
        const val UNUSED_DAYS = 182L
        internal const val DAY_MS = 86_400_000L
    }
}

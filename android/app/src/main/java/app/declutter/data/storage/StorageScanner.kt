package app.declutter.data.storage

import app.declutter.domain.model.CategoryStat
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.ScanProgress
import app.declutter.domain.model.ScanSummary
import app.declutter.domain.model.ScannedFile
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors

/**
 * Walks shared storage once and records folder sizes, per-category totals and
 * every file of 1 MB or more that the user is allowed to clean up. Folders are
 * listed on a few threads; this thread builds the tree, so a folder is always
 * numbered after its parent.
 *
 * Plain Kotlin and java.io only, so it runs in local unit tests.
 */
class StorageScanner(
    private val rules: SafetyRules,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private class MutableDir(val path: String, val parent: Int, val protected: Boolean, val excluded: Boolean) {
        val children = ArrayList<Int>()
        var ownSize = 0L
        var ownFiles = 0L
    }

    fun scan(
        root: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (ScanProgress) -> Unit = {},
    ): ScanResult {
        val started = clock()
        val dirs = ArrayList<MutableDir>().apply { add(MutableDir(root.unixPath, -1, protected = false, excluded = false)) }
        val files = ArrayList<ScannedFile>()
        val categorySize = LongArray(FileCategory.entries.size)
        val categoryCount = LongArray(FileCategory.entries.size)
        var totalFiles = 0L
        var totalSize = 0L
        var skipped = 0L
        var cancelled = false
        var lastProgress = 0L

        val pool = Executors.newFixedThreadPool(THREADS)
        val done = ExecutorCompletionService<Listing>(pool)
        var pending = 0
        fun submit(index: Int) {
            val d = dirs[index]
            done.submit {
                try {
                    list(index, File(d.path), d.protected, d.excluded)
                } catch (e: Exception) {
                    Listing(index, readable = false) // e.g. a folder Android refuses to open
                }
            }
            pending++
        }
        try {
            submit(0)
            while (pending > 0) {
                val listing = done.take().get()
                pending--
                if (cancelled || isCancelled()) {
                    cancelled = true
                    continue // let the threads finish what they already started
                }
                if (!listing.readable) {
                    skipped++ // Android hides Android/data and Android/obb from every app.
                    continue
                }
                val dirIndex = listing.dirIndex
                val dir = dirs[dirIndex]
                for (sub in listing.subdirs) {
                    dirs += MutableDir(sub.path, dirIndex, sub.protected, sub.excluded)
                    dir.children += dirs.lastIndex
                    submit(dirs.lastIndex)
                }
                for (c in categorySize.indices) {
                    categorySize[c] += listing.categorySize[c]
                    categoryCount[c] += listing.categoryCount[c]
                }
                totalFiles += listing.files
                totalSize += listing.bytes
                dir.ownSize += listing.bytes
                dir.ownFiles += listing.files
                files += listing.candidates
                val now = clock()
                if (now - lastProgress >= PROGRESS_INTERVAL_MS) {
                    lastProgress = now
                    onProgress(ScanProgress(totalFiles, totalSize, dirs.size.toLong(), dir.path))
                }
            }
        } finally {
            pool.shutdownNow()
        }

        val nodes = rollUp(dirs)
        val emptyFolders = nodes.indices
            .filter { i -> i > 0 && nodes[i].totalFiles == 0L && !dirs[i].excluded && rules.isRemovableFolder(File(nodes[i].path)) }
            .sortedByDescending { nodes[it].path.count { c -> c == '/' } }
            .map { nodes[it].path }

        files.sortByDescending { it.size }
        val finished = clock()
        val unusedCutoff = finished - ScanResult.UNUSED_DAYS * ScanResult.DAY_MS
        val unused = files.filter { it.lastModified < unusedCutoff }

        val summary = ScanSummary(
            rootPath = root.unixPath,
            totalSize = totalSize,
            totalFiles = totalFiles,
            totalFolders = dirs.size.toLong(),
            skippedFolders = skipped,
            durationMs = finished - started,
            finishedAt = finished,
            categories = FileCategory.entries.map { CategoryStat(it, categorySize[it.ordinal], categoryCount[it.ordinal]) },
            unusedSize = unused.sumOf { it.size },
            unusedFiles = unused.size.toLong(),
            unusedApkSize = unused.filter { it.category == FileCategory.APKS }.sumOf { it.size },
            cancelled = cancelled,
        )
        return ScanResult(summary, nodes, files, emptyFolders)
    }

    private class SubDir(val path: String, val protected: Boolean, val excluded: Boolean)

    /** What one folder holds, added up on a worker thread so the scan thread only merges numbers. */
    private class Listing(val dirIndex: Int, val readable: Boolean) {
        val subdirs = ArrayList<SubDir>()
        val categorySize = LongArray(FileCategory.entries.size)
        val categoryCount = LongArray(FileCategory.entries.size)
        var files = 0L
        var bytes = 0L
        val candidates = ArrayList<ScannedFile>()
    }

    /** Lists one folder. Runs on a worker thread; reads nothing shared but [rules]. */
    private fun list(dirIndex: Int, dir: File, protected: Boolean, excluded: Boolean): Listing {
        val children = dir.listFiles() ?: return Listing(dirIndex, readable = false)
        val l = Listing(dirIndex, readable = true)
        for (child in children) {
            val attrs = readAttributes(child) ?: continue
            when {
                attrs.isSymbolicLink -> Unit // never follow links: avoids loops and double counting
                attrs.isDirectory -> {
                    if (rules.isTrash(child)) continue
                    val childProtected = protected || rules.isProtected(child)
                    val childExcluded = excluded || childProtected || child.name.startsWith(".")
                    l.subdirs += SubDir(child.unixPath, childProtected, childExcluded)
                }
                attrs.isRegularFile -> {
                    val size = attrs.size()
                    val category = if (protected) FileCategory.APP_DATA else FileCategory.fromFileName(child.name)
                    l.categorySize[category.ordinal] += size
                    l.categoryCount[category.ordinal]++
                    l.files++
                    l.bytes += size
                    if (size >= MIN_CANDIDATE_SIZE && !excluded && !child.name.startsWith(".")) {
                        l.candidates += ScannedFile(
                            path = child.unixPath,
                            name = child.name,
                            size = size,
                            lastModified = attrs.lastModifiedTime().toMillis(),
                            category = category,
                        )
                    }
                }
            }
        }
        return l
    }

    /** Children are always found after their parent, so walking backwards adds sizes up from the leaves. */
    private fun rollUp(dirs: List<MutableDir>): List<DirNode> {
        val totalSize = LongArray(dirs.size) { dirs[it].ownSize }
        val totalFiles = LongArray(dirs.size) { dirs[it].ownFiles }
        for (i in dirs.indices.reversed()) {
            val parent = dirs[i].parent
            if (parent >= 0) {
                totalSize[parent] += totalSize[i]
                totalFiles[parent] += totalFiles[i]
            }
        }
        return dirs.mapIndexed { i, d ->
            DirNode(d.path, d.parent, d.children.toIntArray(), d.ownSize, d.ownFiles, totalSize[i], totalFiles[i])
        }
    }

    private fun readAttributes(file: File): BasicFileAttributes? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (e: Exception) {
        null // unreadable entry: skip it rather than fail the whole scan
    }

    companion object {
        const val MIN_CANDIDATE_SIZE = 1024L * 1024L

        /** Shared storage goes through a file-system service that answers several requests at once. */
        private const val THREADS = 4
        private const val PROGRESS_INTERVAL_MS = 150L
    }
}

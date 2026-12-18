package app.declutter.data.trash

import app.declutter.data.storage.SafetyRules
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.TrashEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import app.declutter.data.storage.unixPath
import java.io.File
import java.util.UUID

/** Tells Android's media index (gallery, music apps) that files appeared or disappeared. */
fun interface MediaNotifier {
    fun notifyChanged(paths: List<String>)
}

/**
 * Declutter's own Recycle Bin. Android has no system-wide bin for ordinary
 * files, so removed files are moved (a fast rename on the same storage) into
 * a hidden folder and can be restored until they expire.
 */
class TrashRepository(
    private val trashDir: File,
    private val rules: SafetyRules,
    private val mediaNotifier: MediaNotifier,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val indexFile = File(trashDir, INDEX_FILE)

    private val _entries = MutableStateFlow<List<TrashEntry>>(emptyList())
    /** Newest first. */
    val entries: StateFlow<List<TrashEntry>> = _entries.asStateFlow()

    suspend fun load() = withContext(ioDispatcher) {
        mutex.withLock { _entries.value = readIndex() }
    }

    suspend fun moveToTrash(paths: List<String>): CleanResult = withContext(ioDispatcher) {
        mutex.withLock {
            ensureTrashDir()
            val entries = readIndex().toMutableList()
            val moved = mutableListOf<String>()
            var failed = 0
            var freed = 0L
            for (path in paths) {
                val file = File(path)
                if (!rules.isRemovable(file)) {
                    failed++
                    continue
                }
                val id = UUID.randomUUID().toString()
                val stored = "$id-${file.name}"
                val size = file.length()
                if (file.renameTo(File(trashDir, stored))) {
                    entries.add(0, TrashEntry(id, file.unixPath, stored, size, clock()))
                    moved += file.unixPath
                    freed += size
                } else {
                    failed++
                }
            }
            writeIndex(entries)
            mediaNotifier.notifyChanged(moved)
            CleanResult(moved.size, failed, freed, moved)
        }
    }

    suspend fun restore(ids: Set<String>): CleanResult = withContext(ioDispatcher) {
        mutex.withLock {
            val entries = readIndex().toMutableList()
            val restored = mutableListOf<String>()
            var failed = 0
            var bytes = 0L
            val iterator = entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.id !in ids) continue
                val source = File(trashDir, entry.storedName)
                val target = freeName(File(entry.originalPath))
                target.parentFile?.mkdirs()
                if (source.renameTo(target)) {
                    iterator.remove()
                    restored += target.unixPath
                    bytes += entry.size
                } else {
                    failed++
                }
            }
            writeIndex(entries)
            mediaNotifier.notifyChanged(restored)
            CleanResult(restored.size, failed, bytes, restored)
        }
    }

    /** Deletes for good. Cannot be undone. */
    suspend fun deletePermanently(ids: Set<String>? = null): CleanResult = withContext(ioDispatcher) {
        mutex.withLock {
            val entries = readIndex()
            val (remove, keep) = entries.partition { ids == null || it.id in ids }
            deleteStored(remove, keep)
        }
    }

    /** Removes items older than [maxAgeMs]; called on app start. */
    suspend fun purgeExpired(maxAgeMs: Long = DEFAULT_RETENTION_MS): CleanResult = withContext(ioDispatcher) {
        mutex.withLock {
            val cutoff = clock() - maxAgeMs
            val (expired, keep) = readIndex().partition { it.trashedAt < cutoff }
            if (expired.isEmpty()) CleanResult() else deleteStored(expired, keep)
        }
    }

    private fun deleteStored(remove: List<TrashEntry>, keep: List<TrashEntry>): CleanResult {
        var removed = 0
        var failed = 0
        var freed = 0L
        val stillThere = keep.toMutableList()
        for (entry in remove) {
            val file = File(trashDir, entry.storedName)
            if (!file.exists() || file.delete()) {
                removed++
                freed += entry.size
            } else {
                failed++
                stillThere += entry
            }
        }
        writeIndex(stillThere.sortedByDescending { it.trashedAt })
        return CleanResult(removed, failed, freed)
    }

    /** `photo.jpg` → `photo (1).jpg` if the original name is taken again. */
    private fun freeName(file: File): File {
        if (!file.exists()) return file
        val base = file.nameWithoutExtension
        val ext = file.extension.let { if (it.isEmpty()) "" else ".$it" }
        var n = 1
        while (true) {
            val candidate = File(file.parentFile, "$base ($n)$ext")
            if (!candidate.exists()) return candidate
            n++
        }
    }

    private fun ensureTrashDir() {
        trashDir.mkdirs()
        File(trashDir, ".nomedia").let { if (!it.exists()) it.createNewFile() } // keep it out of the gallery
    }

    private fun readIndex(): List<TrashEntry> = try {
        if (indexFile.exists()) json.decodeFromString<List<TrashEntry>>(indexFile.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList() // a damaged index must not stop the app; files stay on disk
    }

    private fun writeIndex(entries: List<TrashEntry>) {
        ensureTrashDir()
        val tmp = File(trashDir, "$INDEX_FILE.tmp")
        tmp.writeText(json.encodeToString(entries))
        if (!tmp.renameTo(indexFile)) {
            indexFile.delete()
            tmp.renameTo(indexFile)
        }
        _entries.value = entries
    }

    companion object {
        const val DIR_NAME = ".DeclutterTrash"
        const val INDEX_FILE = "index.json"
        const val DEFAULT_RETENTION_MS = 30L * 86_400_000L
    }
}

package app.declutter.data.history

import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.HistoryEntry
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
import java.io.File

/** Remembers every clean-up in a small JSON file in the app's private storage. */
class HistoryRepository(
    private val file: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    /** Newest first. */
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    suspend fun load() = withContext(ioDispatcher) {
        mutex.withLock { _entries.value = read() }
    }

    suspend fun record(action: String, result: CleanResult, toTrash: Boolean) {
        if (result.removed == 0 && result.failed == 0) return
        withContext(ioDispatcher) {
            mutex.withLock {
                val entry = HistoryEntry(clock(), action, result.removed, result.freedBytes, result.failed, toTrash)
                val updated = (listOf(entry) + read()).take(MAX_ENTRIES)
                file.parentFile?.mkdirs()
                file.writeText(json.encodeToString(updated))
                _entries.value = updated
            }
        }
    }

    private fun read(): List<HistoryEntry> = try {
        if (file.exists()) json.decodeFromString<List<HistoryEntry>>(file.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private companion object {
        const val MAX_ENTRIES = 500
    }
}

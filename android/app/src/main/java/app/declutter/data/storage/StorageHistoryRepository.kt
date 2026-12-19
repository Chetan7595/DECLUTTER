package app.declutter.data.storage

import app.declutter.domain.model.StorageInfo
import app.declutter.domain.model.StorageSample
import app.declutter.domain.model.StorageTrend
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
import java.time.LocalDate

/** One free-space sample per day, kept in a small JSON file in the app's private storage. */
class StorageHistoryRepository(
    private val file: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { LocalDate.now().toEpochDay() },
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _samples = MutableStateFlow<List<StorageSample>>(emptyList())
    /** Oldest first. */
    val samples: StateFlow<List<StorageSample>> = _samples.asStateFlow()

    fun today(): Long = clock()

    /** Records [info] as today's sample (the latest reading of the day wins). */
    suspend fun record(info: StorageInfo) {
        if (info.totalBytes <= 0) return
        withContext(ioDispatcher) {
            mutex.withLock {
                val updated = StorageTrend.add(read(), StorageSample(today(), info.freeBytes, info.totalBytes))
                file.parentFile?.mkdirs()
                file.writeText(json.encodeToString(updated))
                _samples.value = updated
            }
        }
    }

    suspend fun load() = withContext(ioDispatcher) {
        mutex.withLock { _samples.value = read() }
    }

    private fun read(): List<StorageSample> = try {
        if (file.exists()) json.decodeFromString<List<StorageSample>>(file.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }
}

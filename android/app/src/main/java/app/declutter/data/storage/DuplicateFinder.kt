package app.declutter.data.storage

import app.declutter.domain.model.ScannedFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Finds files with identical contents in three passes, each more expensive
 * than the last: same size, then same first 64 KB, then same full SHA-256.
 */
class DuplicateFinder(private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {

    /** Groups of 2+ identical files, the most wasted space first. Cancellable. */
    suspend fun find(
        files: List<ScannedFile>,
        onProgress: (doneBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): List<List<ScannedFile>> = withContext(ioDispatcher) {
        val sameSize = files.groupBy { it.size }.values.filter { it.size > 1 }
        val totalBytes = sameSize.sumOf { group -> group.sumOf { it.size } }
        var doneBytes = 0L
        val groups = mutableListOf<List<ScannedFile>>()

        for (group in sameSize) {
            currentCoroutineContext().ensureActive()
            val samePrefix = group.groupByNotNull { hash(it.path, PARTIAL_BYTES) }.filter { it.size > 1 }
            for (candidates in samePrefix) {
                groups += candidates.groupByNotNull { hash(it.path, limit = null) }.filter { it.size > 1 }
            }
            doneBytes += group.sumOf { it.size }
            onProgress(doneBytes, totalBytes)
        }
        groups.sortedByDescending { it.first().size * (it.size - 1) }
    }

    private suspend fun hash(path: String, limit: Long?): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        return try {
            FileInputStream(File(path)).use { input ->
                var remaining = limit ?: Long.MAX_VALUE
                while (remaining > 0) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    remaining -= read
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: java.io.IOException) {
            null // unreadable or deleted meanwhile: leave it out
        }
    }

    private inline fun <T> List<T>.groupByNotNull(key: (T) -> String?): List<List<T>> {
        val map = LinkedHashMap<String, MutableList<T>>()
        for (item in this) {
            val k = key(item) ?: continue
            map.getOrPut(k) { mutableListOf() } += item
        }
        return map.values.toList()
    }

    private companion object {
        const val PARTIAL_BYTES = 64L * 1024L
        const val BUFFER_BYTES = 256 * 1024
    }
}

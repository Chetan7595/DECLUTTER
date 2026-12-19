package app.declutter.data.storage

import app.declutter.domain.model.ScannedFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Finds files with identical contents in three passes, each more expensive
 * than the last: same size, then same first 64 KB, then same full SHA-256.
 *
 * A few files are read at once, and hashes are remembered in [cacheFile] by
 * path, size and date, so searching again only reads new or changed files.
 */
class DuplicateFinder(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cacheFile: File? = null,
) {
    @Serializable
    data class CachedHash(val size: Long, val lastModified: Long, val partial: String? = null, val full: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    /** Groups of 2+ identical files, the most wasted space first. Cancellable. */
    suspend fun find(
        files: List<ScannedFile>,
        onProgress: (doneBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): List<List<ScannedFile>> = withContext(ioDispatcher) {
        val cache = ConcurrentHashMap(readCache())
        fun known(f: ScannedFile) = cache[f.path]?.takeIf { it.size == f.size && it.lastModified == f.lastModified }

        val sameSize = files.groupBy { it.size }.values.filter { it.size > 1 }.flatten()
        val totalBytes = sameSize.sumOf { it.size }
        val done = AtomicLong()

        // Pass 2: same first 64 KB.
        val partial = sameSize.hashAll { f ->
            known(f)?.partial ?: hash(f.path, PARTIAL_BYTES, null)?.also { h ->
                cache[f.path] = (known(f) ?: CachedHash(f.size, f.lastModified)).copy(partial = h)
            }
        }
        val candidates = sameSize.zip(partial)
            .filter { it.second != null }
            .groupBy { (f, h) -> f.size to h }.values
            .filter { it.size > 1 }
            .flatten()
            .map { it.first }

        // Pass 3: same full hash. Everything else already counts as done.
        val unknownBytes = candidates.filter { known(it)?.full == null }.sumOf { it.size }
        done.set(totalBytes - unknownBytes)
        onProgress(done.get(), totalBytes)
        val full = candidates.hashAll { f ->
            known(f)?.full ?: hash(f.path, null, done)?.also { h ->
                cache[f.path] = (known(f) ?: CachedHash(f.size, f.lastModified)).copy(full = h)
                onProgress(done.get(), totalBytes)
            }
        }
        onProgress(totalBytes, totalBytes)
        writeCache(cache, files)

        candidates.zip(full)
            .filter { it.second != null }
            .groupBy { (f, h) -> f.size to h }.values
            .filter { it.size > 1 }
            .map { group -> group.map { it.first } }
            .sortedByDescending { it.first().size * (it.size - 1) }
    }

    /** Runs [hasher] over the files, [PARALLEL_READS] at a time; results keep the input order. */
    private suspend fun List<ScannedFile>.hashAll(hasher: suspend (ScannedFile) -> String?): List<String?> = coroutineScope {
        val permits = Semaphore(PARALLEL_READS)
        map { f -> async { permits.withPermit { hasher(f) } } }.awaitAll()
    }

    private suspend fun hash(path: String, limit: Long?, done: AtomicLong?): String? {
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
                    done?.addAndGet(read.toLong())
                    remaining -= read
                }
            }
            digest.digest().toHex()
        } catch (e: java.io.IOException) {
            null // unreadable or deleted meanwhile: leave it out
        }
    }

    private fun readCache(): Map<String, CachedHash> = try {
        cacheFile?.takeIf { it.exists() }?.let { json.decodeFromString<Map<String, CachedHash>>(it.readText()) } ?: emptyMap()
    } catch (e: Exception) {
        emptyMap() // a damaged cache only costs a slower search
    }

    /** Keeps only files that are still listed, so the cache never grows without bound. */
    private fun writeCache(cache: Map<String, CachedHash>, files: List<ScannedFile>) {
        val target = cacheFile ?: return
        try {
            val live = files.mapTo(HashSet()) { it.path }
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".tmp")
            tmp.writeText(json.encodeToString(cache.filterKeys { it in live }))
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        } catch (e: Exception) {
            // Not fatal: the next search reads the files again.
        }
    }

    private companion object {
        const val PARTIAL_BYTES = 64L * 1024L
        const val BUFFER_BYTES = 256 * 1024
        const val PARALLEL_READS = 3
        private val HEX = "0123456789abcdef".toCharArray()

        fun ByteArray.toHex(): String {
            val out = CharArray(size * 2)
            forEachIndexed { i, b ->
                out[2 * i] = HEX[(b.toInt() shr 4) and 0xF]
                out[2 * i + 1] = HEX[b.toInt() and 0xF]
            }
            return String(out)
        }
    }
}

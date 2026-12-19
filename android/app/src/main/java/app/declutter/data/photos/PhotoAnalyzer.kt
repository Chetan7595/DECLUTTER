package app.declutter.data.photos

import app.declutter.data.storage.SafetyRules
import app.declutter.data.storage.unixPath
import app.declutter.domain.model.PhotoReport
import app.declutter.domain.model.PhotoSignature
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors

/** Decodes a photo, shrunk so its longer side is about [ANALYSIS_SIZE] pixels. Android-specific. */
fun interface PhotoDecoder {
    /** Returns the greyscale picture and the photo's original width and height, or null if unreadable. */
    fun decode(file: File): DecodedPhoto?
}

class DecodedPhoto(val image: GrayImage, val originalWidth: Int, val originalHeight: Int)

/**
 * Finds photos in shared storage and measures them. Measurements are cached in [cacheFile]
 * by path, size and date, so only new or changed photos are decoded on the next run.
 */
class PhotoAnalyzer(
    private val storageRoot: File,
    private val rules: SafetyRules,
    private val decoder: PhotoDecoder,
    private val cacheFile: File,
    private val grouper: SimilarPhotoGrouper = SimilarPhotoGrouper(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Photos in user folders (not app storage, hidden folders or the trash), newest first.
     * Each entry is read once: shared storage makes every extra size or date lookup slow.
     */
    fun findPhotos(): List<File> {
        val found = ArrayList<Pair<File, Long>>()
        val stack = ArrayDeque<File>().apply { addLast(storageRoot) }
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            for (child in dir.listFiles() ?: continue) {
                val attrs = attributes(child) ?: continue
                when {
                    attrs.isSymbolicLink -> Unit
                    attrs.isDirectory -> if (rules.isCandidate(child) && !rules.isChatMedia(child)) stack.addLast(child)
                    attrs.isRegularFile ->
                        if (child.extension.lowercase() in PHOTO_EXTENSIONS && attrs.size() >= MIN_SIZE && rules.isCandidate(child)) {
                            found += child to attrs.lastModifiedTime().toMillis()
                        }
                }
            }
        }
        return found.sortedByDescending { it.second }.map { it.first }
    }

    /** Measures [photos], decoding new or changed ones on a few threads at once. */
    fun analyze(
        photos: List<File>,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PhotoReport {
        val cache = readCache()
        val results = arrayOfNulls<PhotoSignature>(photos.size)
        val pool = Executors.newFixedThreadPool(DECODE_THREADS)
        val done = ExecutorCompletionService<Unit>(pool)
        try {
            photos.forEachIndexed { index, file ->
                done.submit({ if (!isCancelled()) results[index] = measure(file, cache) }, Unit)
            }
            repeat(photos.size) { finished ->
                done.take()
                onProgress(finished + 1, photos.size)
            }
        } finally {
            pool.shutdownNow()
        }
        val signatures = results.filterNotNull()
        writeCache(signatures)
        return PhotoReport(
            similar = grouper.group(signatures),
            blurry = signatures.filter(::isPossiblyBlurry).sortedBy { it.sharpness },
            photosChecked = signatures.size,
            finishedAt = clock(),
        )
    }

    /** Uses the cached measurements when the photo hasn't changed; otherwise decodes it. */
    private fun measure(file: File, cache: Map<String, PhotoSignature>): PhotoSignature? {
        val path = file.unixPath
        val attrs = attributes(file) ?: return null
        val size = attrs.size()
        val modified = attrs.lastModifiedTime().toMillis()
        cache[path]?.takeIf { it.size == size && it.lastModified == modified }?.let { return it }
        val decoded = try {
            decoder.decode(file)
        } catch (e: Exception) {
            null
        } ?: return null
        return PhotoSignature(
            path = path,
            size = size,
            lastModified = modified,
            width = decoded.originalWidth,
            height = decoded.originalHeight,
            hash = ImageSignals.dHash(decoded.image),
            sharpness = ImageSignals.sharpness(decoded.image),
            contrast = ImageSignals.contrast(decoded.image),
            verticalHash = ImageSignals.verticalDHash(decoded.image),
        )
    }

    private fun attributes(file: File): BasicFileAttributes? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (e: Exception) {
        null
    }

    private fun readCache(): Map<String, PhotoSignature> = try {
        if (cacheFile.exists()) json.decodeFromString<List<PhotoSignature>>(cacheFile.readText()).associateBy { it.path } else emptyMap()
    } catch (e: Exception) {
        emptyMap() // a damaged cache only costs a slower run
    }

    /** Keeps only photos that still exist, so the cache never grows without bound. */
    private fun writeCache(signatures: List<PhotoSignature>) {
        try {
            cacheFile.parentFile?.mkdirs()
            val tmp = File(cacheFile.path + ".tmp")
            tmp.writeText(json.encodeToString(signatures))
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.delete()
                tmp.renameTo(cacheFile)
            }
        } catch (e: Exception) {
            // Not fatal: the next run decodes again.
        }
    }

    companion object {
        const val ANALYSIS_SIZE = 512

        /** Decoding is CPU work; a few at once use the cores without running out of memory. */
        private const val DECODE_THREADS = 3
        private const val MIN_SIZE = 20L * 1024
        private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")

        /** Camera formats only; screenshots and graphics are often flat on purpose. */
        private val CAMERA_EXTENSIONS = setOf("jpg", "jpeg", "heic", "heif")
        private const val BLUR_SHARPNESS = 30.0
        private const val MIN_CONTRAST = 20.0

        /** Has real content (not a flat picture) but almost no crisp edges. */
        fun isPossiblyBlurry(photo: PhotoSignature): Boolean =
            photo.path.substringAfterLast('.').lowercase() in CAMERA_EXTENSIONS &&
                photo.sharpness < BLUR_SHARPNESS &&
                photo.contrast >= MIN_CONTRAST
    }
}

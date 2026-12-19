package app.declutter.data.photos

import app.declutter.data.storage.SafetyRules
import app.declutter.data.storage.unixPath
import app.declutter.domain.model.PhotoReport
import app.declutter.domain.model.PhotoSignature
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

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

    /** Photos in user folders (not app storage, hidden folders or the trash), newest first. */
    fun findPhotos(): List<File> =
        storageRoot.walkTopDown()
            .onEnter { d -> d == storageRoot || (rules.isCandidate(d) && !rules.isChatMedia(d)) }
            .filter { it.isFile && it.extension.lowercase() in PHOTO_EXTENSIONS && it.length() >= MIN_SIZE && rules.isCandidate(it) }
            .sortedByDescending { it.lastModified() }
            .toList()

    fun analyze(
        photos: List<File>,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PhotoReport {
        val cache = readCache()
        val signatures = ArrayList<PhotoSignature>(photos.size)
        photos.forEachIndexed { index, file ->
            if (isCancelled()) return@forEachIndexed
            val path = file.unixPath
            val size = file.length()
            val modified = file.lastModified()
            val cached = cache[path]?.takeIf { it.size == size && it.lastModified == modified }
            val signature = cached ?: decoder.decode(file)?.let { decoded ->
                PhotoSignature(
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
            if (signature != null) signatures += signature
            onProgress(index + 1, photos.size)
        }
        writeCache(signatures)
        return PhotoReport(
            similar = grouper.group(signatures),
            blurry = signatures.filter(::isPossiblyBlurry).sortedBy { it.sharpness },
            photosChecked = signatures.size,
            finishedAt = clock(),
        )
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

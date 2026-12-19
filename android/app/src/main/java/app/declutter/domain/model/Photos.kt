package app.declutter.domain.model

import kotlinx.serialization.Serializable

/** What Declutter measured about one photo. Cached on disk between runs. */
@Serializable
data class PhotoSignature(
    val path: String,
    val size: Long,
    /** Epoch milliseconds; with [size], tells whether the cached entry is still valid. */
    val lastModified: Long,
    /** Original size in pixels. */
    val width: Int,
    val height: Int,
    /** Left-to-right difference hash of the picture. */
    val hash: Long,
    /** Variance of the Laplacian at the analysis size; low means blurry. */
    val sharpness: Double,
    /** Standard deviation of brightness; low means a flat picture. */
    val contrast: Double,
    /** Top-to-bottom difference hash. */
    val verticalHash: Long = 0,
) {
    val name: String get() = path.substringAfterLast('/')
}

data class PhotoReport(
    /** Groups of near-identical photos, best photo first in each group. */
    val similar: List<List<PhotoSignature>>,
    /** Possibly blurry photos, blurriest first. */
    val blurry: List<PhotoSignature>,
    val photosChecked: Int,
    val finishedAt: Long,
)

package app.declutter.data.photos

import app.declutter.domain.model.PhotoSignature

/**
 * Groups photos whose two difference hashes together are within [maxDistance] of 128 bits
 * (burst shots, the same screenshot saved twice, a photo and its edited copy).
 */
class SimilarPhotoGrouper(private val maxDistance: Int = DEFAULT_MAX_DISTANCE) {

    /** Groups of two or more, each sorted best photo first; groups with the most to free come first. */
    fun group(photos: List<PhotoSignature>): List<List<PhotoSignature>> {
        val parent = IntArray(photos.size) { it }
        fun find(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        for (i in photos.indices) {
            for (j in i + 1 until photos.size) {
                if (distance(photos[i], photos[j]) <= maxDistance) {
                    parent[find(i)] = find(j)
                }
            }
        }
        return photos.indices
            .groupBy(::find)
            .values
            .filter { it.size > 1 }
            .map { members -> members.map { photos[it] }.sortedWith(BEST_FIRST) }
            .sortedByDescending { group -> group.drop(1).sumOf { it.size } }
    }

    companion object {
        /** Out of 128 bits. Low enough that different scenes are not grouped. */
        const val DEFAULT_MAX_DISTANCE = 12

        fun distance(a: PhotoSignature, b: PhotoSignature): Int =
            ImageSignals.distance(a.hash, b.hash) + ImageSignals.distance(a.verticalHash, b.verticalHash)

        /** Sharpest first, then the most pixels, then the biggest file. */
        val BEST_FIRST: Comparator<PhotoSignature> =
            compareByDescending<PhotoSignature> { it.sharpness }
                .thenByDescending { it.width.toLong() * it.height }
                .thenByDescending { it.size }
    }
}

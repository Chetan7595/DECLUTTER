package app.declutter.data.photos

import kotlin.math.max
import kotlin.math.sqrt

/** A greyscale picture: [pixels] holds 0..255 values, row by row. */
class GrayImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "Bad image size" }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * width + x]
}

/** Measurements used to find similar and blurry photos. Pure Kotlin, so unit-tested on the JVM. */
object ImageSignals {

    /**
     * Difference hash: shrinks the picture to 9×8 and records, for each pixel, whether it is
     * brighter than its right neighbour. Near-identical photos differ in only a few of the 64 bits.
     */
    fun dHash(image: GrayImage): Long {
        val small = resize(image, 9, 8)
        var hash = 0L
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                hash = hash shl 1
                if (small[y * 9 + x] > small[y * 9 + x + 1]) hash = hash or 1L
            }
        }
        return hash
    }

    /** Like [dHash] but compares each pixel with the one below, so top-to-bottom changes count too. */
    fun verticalDHash(image: GrayImage): Long {
        val small = resize(image, 8, 9)
        var hash = 0L
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                hash = hash shl 1
                if (small[y * 8 + x] > small[(y + 1) * 8 + x]) hash = hash or 1L
            }
        }
        return hash
    }

    fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Variance of the Laplacian: high for crisp edges, low for blurry pictures. */
    fun sharpness(image: GrayImage): Double {
        if (image.width < 3 || image.height < 3) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until image.height - 1) {
            for (x in 1 until image.width - 1) {
                val lap = (image[x - 1, y] + image[x + 1, y] + image[x, y - 1] + image[x, y + 1] - 4 * image[x, y]).toDouble()
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        val mean = sum / n
        return sumSq / n - mean * mean
    }

    /** Standard deviation of brightness: near zero for flat, featureless pictures. */
    fun contrast(image: GrayImage): Double {
        val mean = image.pixels.average()
        val variance = image.pixels.sumOf { (it - mean) * (it - mean) } / image.pixels.size
        return sqrt(variance)
    }

    /** Box-filter resize; each output pixel is the average of the input pixels it covers. */
    internal fun resize(image: GrayImage, width: Int, height: Int): DoubleArray {
        val out = DoubleArray(width * height)
        for (ty in 0 until height) {
            val y0 = ty * image.height / height
            val y1 = max(y0 + 1, (ty + 1) * image.height / height)
            for (tx in 0 until width) {
                val x0 = tx * image.width / width
                val x1 = max(x0 + 1, (tx + 1) * image.width / width)
                var sum = 0L
                for (y in y0 until y1) for (x in x0 until x1) sum += image[x, y]
                out[ty * width + tx] = sum.toDouble() / ((y1 - y0) * (x1 - x0))
            }
        }
        return out
    }
}

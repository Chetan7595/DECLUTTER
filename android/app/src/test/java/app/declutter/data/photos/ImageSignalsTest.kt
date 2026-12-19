package app.declutter.data.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSignalsTest {

    /** A 64×48 scene: a diagonal gradient with a dark square; [mirrored] flips it left to right. */
    private fun scene(shift: Int = 0, brightness: Int = 0, mirrored: Boolean = false): GrayImage {
        val w = 64
        val h = 48
        return GrayImage(w, h, IntArray(w * h) { i ->
            val x = if (mirrored) w - 1 - i % w else i % w
            val y = i / w
            val base = if (x in (20 + shift)..(40 + shift) && y in 10..30) 30 else 40 + x * 2 + y
            (base + brightness).coerceIn(0, 255)
        })
    }

    private fun checkerboard(size: Int = 64, cell: Int = 4) =
        GrayImage(size, size, IntArray(size * size) { i -> if ((i % size / cell + i / size / cell) % 2 == 0) 0 else 255 })

    private fun boxBlur(image: GrayImage, radius: Int): GrayImage {
        val out = IntArray(image.pixels.size)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            var sum = 0
            var n = 0
            for (dy in -radius..radius) for (dx in -radius..radius) {
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until image.width && yy in 0 until image.height) {
                    sum += image[xx, yy]
                    n++
                }
            }
            out[y * image.width + x] = sum / n
        }
        return GrayImage(image.width, image.height, out)
    }

    @Test
    fun `the same picture has the same hash, even a little brighter`() {
        val a = ImageSignals.dHash(scene())
        assertEquals(0, ImageSignals.distance(a, ImageSignals.dHash(scene())))
        assertTrue(ImageSignals.distance(a, ImageSignals.dHash(scene(brightness = 10))) <= 2)
    }

    private fun distance(a: GrayImage, b: GrayImage) =
        ImageSignals.distance(ImageSignals.dHash(a), ImageSignals.dHash(b)) +
            ImageSignals.distance(ImageSignals.verticalDHash(a), ImageSignals.verticalDHash(b))

    @Test
    fun `a slightly moved subject stays close, a different picture does not`() {
        assertTrue(distance(scene(), scene(shift = 1)) <= SimilarPhotoGrouper.DEFAULT_MAX_DISTANCE)
        assertTrue(distance(scene(), scene(mirrored = true)) > SimilarPhotoGrouper.DEFAULT_MAX_DISTANCE)
    }

    @Test
    fun `the vertical hash tells apart pictures that differ only top to bottom`() {
        val lightTop = GrayImage(32, 32, IntArray(32 * 32) { i -> 230 - (i / 32) * 6 })
        val darkTop = GrayImage(32, 32, IntArray(32 * 32) { i -> 40 + (i / 32) * 6 })
        assertEquals(ImageSignals.dHash(lightTop), ImageSignals.dHash(darkTop))
        assertTrue(ImageSignals.distance(ImageSignals.verticalDHash(lightTop), ImageSignals.verticalDHash(darkTop)) > 32)
    }

    @Test
    fun `blurring lowers sharpness`() {
        val sharp = ImageSignals.sharpness(checkerboard())
        val blurred = ImageSignals.sharpness(boxBlur(checkerboard(), 2))
        assertTrue("sharp=$sharp blurred=$blurred", blurred < sharp / 10)
    }

    @Test
    fun `flat pictures have no contrast`() {
        assertEquals(0.0, ImageSignals.contrast(GrayImage(8, 8, IntArray(64) { 128 })), 0.0001)
        assertEquals(127.5, ImageSignals.contrast(checkerboard()), 0.0001)
    }
}

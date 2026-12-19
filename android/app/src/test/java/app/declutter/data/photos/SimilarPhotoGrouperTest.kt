package app.declutter.data.photos

import app.declutter.domain.model.PhotoSignature
import org.junit.Assert.assertEquals
import org.junit.Test

class SimilarPhotoGrouperTest {

    private fun photo(name: String, hash: Long, sharpness: Double = 100.0, size: Long = 1000) =
        PhotoSignature("/s/$name", size, 0, 4000, 3000, hash, sharpness, 50.0)

    @Test
    fun `photos within the distance are grouped, chained matches included`() {
        val groups = SimilarPhotoGrouper(maxDistance = 2).group(
            listOf(
                photo("a", 0b0000L),
                photo("b", 0b0011L), // 2 bits from a
                photo("c", 0b1111L), // 2 bits from b, 4 from a: joins through b
                photo("far", -1L), // 64 bits away
            ),
        )
        assertEquals(1, groups.size)
        assertEquals(setOf("a", "b", "c"), groups.single().map { it.name }.toSet())
    }

    @Test
    fun `the sharpest photo comes first and groups with more to free come first`() {
        val groups = SimilarPhotoGrouper(maxDistance = 0).group(
            listOf(
                photo("small-blurry", 1L, sharpness = 10.0, size = 100),
                photo("small-sharp", 1L, sharpness = 90.0, size = 100),
                photo("big-1", 2L, sharpness = 50.0, size = 5000),
                photo("big-2", 2L, sharpness = 40.0, size = 5000),
            ),
        )
        assertEquals(listOf("big-1", "big-2"), groups[0].map { it.name })
        assertEquals(listOf("small-sharp", "small-blurry"), groups[1].map { it.name })
    }
}

package app.declutter.data.photos

import app.declutter.data.storage.SafetyRules
import app.declutter.domain.model.PhotoSignature
import app.declutter.writeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhotoAnalyzerTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    /** Photos are decoded on several threads, so record them in a thread-safe list. */
    private val decoded: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    /** Pictures are chosen by file name: "a*" and "b*" are two different scenes, "blur*" is out of focus. */
    private val decoder = PhotoDecoder { file ->
        decoded += file.name
        val size = 32
        val pixels = when {
            file.name.startsWith("blur") -> IntArray(size * size) { i -> 200 - (i % size) * 4 } // smooth ramp, no edges
            file.name.startsWith("a") -> IntArray(size * size) { i -> if ((i % size / 4 + i / size / 4) % 2 == 0) 0 else 255 }
            else -> IntArray(size * size) { i -> if (i / size < size / 2) 20 else 230 }
        }
        DecodedPhoto(GrayImage(size, size, pixels), 4000, 3000)
    }

    private fun analyzer() = PhotoAnalyzer(root, SafetyRules(root, File(root, ".DeclutterTrash")), decoder, File(tmp.root, "cache.json"))

    @Before
    fun setUp() {
        root = tmp.newFolder("storage")
        root.writeFile("DCIM/Camera/a1.jpg", 40_000)
        root.writeFile("DCIM/Camera/a2.jpg", 50_000)
        root.writeFile("DCIM/Camera/b1.jpg", 30_000)
        root.writeFile("DCIM/Camera/blur1.jpg", 30_000)
        root.writeFile("DCIM/Camera/tiny.jpg", 1_000)
        root.writeFile("DCIM/.thumbnails/a3.jpg", 40_000)
        root.writeFile("Android/media/com.app/a4.jpg", 40_000)
        root.writeFile("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/a5.jpg", 40_000)
        root.writeFile("Documents/notes.txt", 40_000)
    }

    @Test
    fun `only photos in user folders are checked`() {
        val names = analyzer().findPhotos().map { it.name }.toSet()
        assertEquals(setOf("a1.jpg", "a2.jpg", "b1.jpg", "blur1.jpg"), names)
    }

    @Test
    fun `identical scenes are grouped and the other photos are not`() {
        val report = analyzer().run { analyze(findPhotos()) }
        assertEquals(1, report.similar.size)
        assertEquals(setOf("a1.jpg", "a2.jpg"), report.similar.single().map { it.name }.toSet())
        assertEquals(4, report.photosChecked)
    }

    @Test
    fun `flat-edged camera photos are reported as possibly blurry`() {
        val report = analyzer().run { analyze(findPhotos()) }
        assertEquals(listOf("blur1.jpg"), report.blurry.map { it.name })
    }

    @Test
    fun `a second run reuses the cache and only decodes changed photos`() {
        analyzer().run { analyze(findPhotos()) }
        assertEquals(4, decoded.size)
        decoded.clear()
        File(root, "DCIM/Camera/b1.jpg").writeBytes(ByteArray(31_000))
        analyzer().run { analyze(findPhotos()) }
        assertEquals(listOf("b1.jpg"), decoded.toList())
    }

    @Test
    fun `blur check ignores screenshots and flat pictures`() {
        fun sig(path: String, sharpness: Double, contrast: Double) = PhotoSignature(path, 1, 1, 1, 1, 0, sharpness, contrast)
        assertTrue(PhotoAnalyzer.isPossiblyBlurry(sig("/p/a.jpg", 5.0, 50.0)))
        assertFalse(PhotoAnalyzer.isPossiblyBlurry(sig("/p/a.png", 5.0, 50.0)))
        assertFalse(PhotoAnalyzer.isPossiblyBlurry(sig("/p/a.jpg", 5.0, 3.0)))
        assertFalse(PhotoAnalyzer.isPossiblyBlurry(sig("/p/a.jpg", 500.0, 50.0)))
    }
}

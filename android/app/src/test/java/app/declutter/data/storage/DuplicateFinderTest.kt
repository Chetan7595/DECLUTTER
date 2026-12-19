package app.declutter.data.storage

import app.declutter.MB
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.ScannedFile
import app.declutter.writeFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DuplicateFinderTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun scanned(file: File) = ScannedFile(file.absolutePath, file.name, file.length(), file.lastModified(), FileCategory.OTHER)

    @Test
    fun `finds identical files and ignores same-size different ones`() = runTest {
        val root = tmp.root
        val a = root.writeFile("a/one.bin", 2 * MB, fill = 7)
        val b = root.writeFile("b/two.bin", 2 * MB, fill = 7)
        val c = root.writeFile("c/three.bin", 2 * MB, fill = 7)
        // Same size and same first 64 KB, differs at the end: must not count.
        val d = root.writeFile("d/four.bin", 2 * MB, fill = 7).apply {
            val bytes = readBytes()
            bytes[bytes.lastIndex] = 9
            writeBytes(bytes)
        }
        val e = root.writeFile("e/five.bin", 1 * MB, fill = 7)

        val groups = DuplicateFinder(Dispatchers.Unconfined).find(listOf(a, b, c, d, e).map(::scanned))

        assertEquals(1, groups.size)
        assertEquals(setOf("one.bin", "two.bin", "three.bin"), groups.single().map { it.name }.toSet())
    }

    @Test
    fun `missing files are skipped`() = runTest {
        val a = tmp.root.writeFile("a.bin", MB)
        val ghost = ScannedFile(File(tmp.root, "gone.bin").absolutePath, "gone.bin", MB.toLong(), 0, FileCategory.OTHER)
        val groups = DuplicateFinder(Dispatchers.Unconfined).find(listOf(scanned(a), ghost))
        assertEquals(0, groups.size)
    }

    @Test
    fun `remembered hashes are used until a file changes`() = runTest {
        val root = tmp.root
        val a = root.writeFile("a.bin", 2 * MB, fill = 7)
        val b = root.writeFile("b.bin", 2 * MB, fill = 7)
        val c = root.writeFile("c.bin", 2 * MB, fill = 7)
        val cache = File(root, "hashes.json")
        val finder = DuplicateFinder(Dispatchers.Unconfined, cache)
        assertEquals(3, finder.find(listOf(a, b, c).map(::scanned)).single().size)
        assertTrue(cache.readText().contains("b.bin"))

        // New contents and a new date: the old hash must not be reused.
        b.writeBytes(ByteArray(2 * MB) { 9 })
        b.setLastModified(b.lastModified() + 5_000)
        val again = DuplicateFinder(Dispatchers.Unconfined, cache).find(listOf(a, b, c).map(::scanned))
        assertEquals(setOf("a.bin", "c.bin"), again.single().map { it.name }.toSet())
    }

    @Test
    fun `progress ends at the total`() = runTest {
        val files = (1..3).map { tmp.root.writeFile("f$it.bin", MB, fill = 1) }
        var last = 0L to -1L
        DuplicateFinder(Dispatchers.Unconfined).find(files.map(::scanned)) { d, t -> last = d to t }
        assertEquals(3L * MB to 3L * MB, last)
    }
}

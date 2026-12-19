package app.declutter.data.storage

import app.declutter.MB
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.FileQuery
import app.declutter.writeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageScannerTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var scanner: StorageScanner

    @Before
    fun setUp() {
        root = tmp.newFolder("storage")
        scanner = StorageScanner(SafetyRules(root, File(root, ".DeclutterTrash")))
        root.writeFile("Movies/old.mp4", 3 * MB, ageDays = 400)
        root.writeFile("Movies/new.mp4", 2 * MB)
        root.writeFile("Download/app.apk", 1 * MB, ageDays = 30)
        root.writeFile("Download/note.txt", 100)
        root.writeFile("Android/media/com.app/cache.bin", 2 * MB, ageDays = 400)
        root.writeFile(".hidden/big.bin", 2 * MB, ageDays = 400)
        root.writeFile(".DeclutterTrash/x-trashed.mp4", 5 * MB)
        File(root, "Empty/Nested").mkdirs()
        File(root, "Ringtones").mkdirs()
        File(root, "DCIM/OldAlbum").mkdirs()
    }

    @Test
    fun `every folder is numbered after its parent, deep trees included`() {
        repeat(30) { i -> root.writeFile("Deep/a$i/b/c/file.txt", 10) }
        val result = scanner.scan(root)
        result.dirs.forEachIndexed { i, d ->
            if (d.parent >= 0) {
                assertTrue("${d.path} before its parent", d.parent < i)
                assertTrue(i in result.dirs[d.parent].children)
                assertTrue(d.path.startsWith(result.dirs[d.parent].path + "/"))
            }
        }
        assertEquals(36L, result.summary.totalFiles)
    }

    @Test
    fun `totals include every readable file but skip the trash`() {
        val result = scanner.scan(root)
        assertEquals(6L, result.summary.totalFiles)
        assertEquals(10L * MB + 100, result.summary.totalSize)
        assertFalse(result.summary.cancelled)
    }

    @Test
    fun `only user files of 1 MB or more are candidates, biggest first`() {
        val names = scanner.scan(root).files.map { it.name }
        assertEquals(listOf("old.mp4", "new.mp4", "app.apk"), names)
    }

    @Test
    fun `app storage is counted as app data`() {
        val stats = scanner.scan(root).summary.categories.associateBy { it.category }
        assertEquals(2L * MB, stats.getValue(FileCategory.APP_DATA).size)
        assertEquals(5L * MB, stats.getValue(FileCategory.VIDEOS).size)
    }

    @Test
    fun `unused means candidates older than six months`() {
        val summary = scanner.scan(root).summary
        assertEquals(1L, summary.unusedFiles)
        assertEquals(3L * MB, summary.unusedSize)
    }

    @Test
    fun `old installers are tracked separately so they are not counted twice`() {
        root.writeFile("Download/old-setup.apk", 4 * MB, ageDays = 400)
        val summary = scanner.scan(root).summary
        assertEquals(7L * MB, summary.unusedSize)
        assertEquals(4L * MB, summary.unusedApkSize)
    }

    @Test
    fun `empty folders are listed deepest first, standard folders excluded`() {
        val empty = scanner.scan(root).emptyFolders.map { it.removePrefix(root.unixPath) }
        // Standard folders such as Ringtones stay, even when empty; folders inside them may go.
        assertEquals(setOf("/Empty/Nested", "/Empty", "/DCIM/OldAlbum"), empty.toSet())
        assertTrue(empty.indexOf("/Empty/Nested") < empty.indexOf("/Empty"))
    }

    @Test
    fun `folder view rolls sizes up and sorts biggest first`() {
        val view = scanner.scan(root).folderView()
        assertNotNull(view)
        val entries = view!!.entries
        assertEquals(listOf(5L * MB, 2L * MB, 2L * MB, 1L * MB + 100), entries.map { it.size })
        assertEquals("Movies", entries.first().name)
        assertEquals(setOf("Android", ".hidden"), entries.subList(1, 3).map { it.name }.toSet())
    }

    @Test
    fun `query filters by age, size, category and search`() {
        val result = scanner.scan(root)
        assertEquals(listOf("old.mp4"), result.query(FileQuery(minSize = MB.toLong(), unusedDays = 182)).map { it.name })
        assertEquals(listOf("old.mp4"), result.query(FileQuery(minSize = 3L * MB)).map { it.name })
        assertEquals(listOf("app.apk"), result.query(FileQuery(minSize = 0, category = FileCategory.APKS)).map { it.name })
        assertEquals(listOf("new.mp4"), result.query(FileQuery(minSize = 0, search = "NEW")).map { it.name })
    }

    @Test
    fun `withoutFiles updates totals and folder sizes`() {
        val result = scanner.scan(root)
        val old = result.files.first { it.name == "old.mp4" }
        val updated = result.withoutFiles(listOf(old.path))
        assertEquals(result.summary.totalSize - 3L * MB, updated.summary.totalSize)
        assertEquals(0L, updated.summary.unusedFiles)
        assertEquals(2L * MB, updated.folderView(File(root, "Movies").unixPath)!!.size)
        assertTrue(updated.files.none { it.name == "old.mp4" })
    }

    @Test
    fun `a cancelled scan says so`() {
        val result = scanner.scan(root, isCancelled = { true })
        assertTrue(result.summary.cancelled)
    }
}

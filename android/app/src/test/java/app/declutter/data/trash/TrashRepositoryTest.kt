package app.declutter.data.trash

import app.declutter.data.storage.SafetyRules
import app.declutter.data.storage.unixPath
import app.declutter.writeFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrashRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var trashDir: File
    private var now = 1_000_000_000L
    private val notified = mutableListOf<String>()

    private fun repo() = TrashRepository(
        trashDir = trashDir,
        rules = SafetyRules(root, trashDir),
        mediaNotifier = { notified += it },
        ioDispatcher = Dispatchers.Unconfined,
        clock = { now },
    )

    @Before
    fun setUp() {
        root = tmp.newFolder("storage")
        trashDir = File(root, TrashRepository.DIR_NAME)
    }

    @Test
    fun `move then restore puts the file back`() = runTest {
        val file = root.writeFile("Download/video.mp4", 2048)
        val repo = repo()

        val moved = repo.moveToTrash(listOf(file.absolutePath))
        assertEquals(1, moved.removed)
        assertEquals(2048L, moved.freedBytes)
        assertFalse(file.exists())
        assertTrue(File(trashDir, ".nomedia").exists())
        assertEquals(1, repo.entries.value.size)

        val restored = repo.restore(setOf(repo.entries.value.single().id))
        assertEquals(1, restored.removed)
        assertTrue(file.exists())
        assertTrue(repo.entries.value.isEmpty())
        assertTrue(file.unixPath in notified)
    }

    @Test
    fun `restore picks a new name when the original is taken`() = runTest {
        val file = root.writeFile("Download/a.txt", 10)
        val repo = repo()
        repo.moveToTrash(listOf(file.absolutePath))
        root.writeFile("Download/a.txt", 5)

        repo.restore(setOf(repo.entries.value.single().id))
        assertTrue(File(root, "Download/a (1).txt").exists())
        assertEquals(5L, file.length())
    }

    @Test
    fun `protected and hidden files are refused`() = runTest {
        val appData = root.writeFile("Android/data/com.x/file.bin", 10)
        val hidden = root.writeFile(".private/file.bin", 10)
        val result = repo().moveToTrash(listOf(appData.absolutePath, hidden.absolutePath, "/system/x"))
        assertEquals(0, result.removed)
        assertEquals(3, result.failed)
        assertTrue(appData.exists() && hidden.exists())
    }

    @Test
    fun `index survives a restart`() = runTest {
        val file = root.writeFile("Music/song.mp3", 10)
        repo().moveToTrash(listOf(file.absolutePath))

        val reopened = repo()
        reopened.load()
        assertEquals("song.mp3", reopened.entries.value.single().name)
    }

    @Test
    fun `purge removes only expired items`() = runTest {
        val repo = repo()
        val old = root.writeFile("old.bin", 10)
        repo.moveToTrash(listOf(old.absolutePath))
        now += 31L * 86_400_000L
        val fresh = root.writeFile("fresh.bin", 10)
        repo.moveToTrash(listOf(fresh.absolutePath))

        val purged = repo.purgeExpired()
        assertEquals(1, purged.removed)
        assertEquals(listOf("fresh.bin"), repo.entries.value.map { it.name })
    }

    @Test
    fun `delete permanently empties the trash`() = runTest {
        val repo = repo()
        repo.moveToTrash(listOf(root.writeFile("a.bin", 10).absolutePath, root.writeFile("b.bin", 10).absolutePath))
        val result = repo.deletePermanently()
        assertEquals(2, result.removed)
        assertTrue(repo.entries.value.isEmpty())
        assertEquals(setOf(".nomedia", TrashRepository.INDEX_FILE), trashDir.list()!!.toSet())
    }
}

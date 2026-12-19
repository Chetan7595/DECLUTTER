package app.declutter.data.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SafetyRulesTest {

    @get:Rule val tmp = TemporaryFolder()

    private val root by lazy { tmp.newFolder("storage") }
    private val rules by lazy { SafetyRules(root, File(root, ".DeclutterTrash")) }

    @Test
    fun `normal user files are candidates`() {
        assertTrue(rules.isCandidate(File(root, "Download/movie.mp4")))
        assertTrue(rules.isCandidate(File(root, "DCIM/Camera/IMG.jpg")))
    }

    @Test
    fun `app storage, hidden paths and the trash are never candidates`() {
        assertFalse(rules.isCandidate(File(root, "Android/media/com.whatsapp/x.jpg")))
        assertFalse(rules.isCandidate(File(root, "android/data/x.bin")))
        assertFalse(rules.isCandidate(File(root, ".hidden/file.mp4")))
        assertFalse(rules.isCandidate(File(root, "Music/.secret.mp3")))
        assertFalse(rules.isCandidate(File(root, ".DeclutterTrash/abc-file.mp4")))
        assertTrue(rules.isProtected(File(root, "Android/obb/game.obb")))
    }

    @Test
    fun `standard Android folders are never removed, even when empty`() {
        assertFalse(rules.isRemovableFolder(File(root, "DCIM")))
        assertFalse(rules.isRemovableFolder(File(root, "ringtones")))
        assertFalse(rules.isRemovableFolder(File(root, "Android")))
        assertTrue(rules.isRemovableFolder(File(root, "OldApp")))
        assertTrue(rules.isRemovableFolder(File(root, "DCIM/OldAlbum")))
    }

    @Test
    fun `paths outside storage or escaping it are rejected`() {
        assertFalse(rules.isCandidate(File("/system/app/x.apk")))
        assertFalse(rules.isCandidate(File(root.parentFile, "storage-other/x.mp4")))
        assertFalse(rules.isCandidate(File(root, "Download/../../etc/passwd")))
        assertFalse(rules.isCandidate(root))
    }

    @Test
    fun `removable requires an existing file`() {
        val dir = File(root, "Download").apply { mkdirs() }
        val file = File(dir, "a.bin").apply { writeText("x") }
        assertTrue(rules.isRemovable(file))
        assertFalse(rules.isRemovable(dir))
        assertFalse(rules.isRemovable(File(dir, "missing.bin")))
    }
}

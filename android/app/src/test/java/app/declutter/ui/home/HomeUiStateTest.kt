package app.declutter.ui.home

import app.declutter.MB
import app.declutter.data.storage.SafetyRules
import app.declutter.data.storage.StorageScanner
import app.declutter.writeFile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeUiStateTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `space to free counts an old installer once, not as both junk and unused`() {
        val root = tmp.newFolder("storage")
        root.writeFile("Movies/old.mp4", 40 * MB, ageDays = 400)
        root.writeFile("Download/old-setup.apk", 12 * MB, ageDays = 400)
        val summary = StorageScanner(SafetyRules(root, File(root, ".DeclutterTrash"))).scan(root).summary

        // The Junk screen reports the 12 MB installer as junk.
        val state = HomeUiState(summary = summary, junkBytes = 12L * MB)

        assertEquals(52L * MB, state.freeableBytes)
    }

    @Test
    fun `space to free is junk alone before the first scan`() {
        assertEquals(5L * MB, HomeUiState(junkBytes = 5L * MB).freeableBytes)
    }
}

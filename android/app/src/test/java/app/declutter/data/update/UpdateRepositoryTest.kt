package app.declutter.data.update

import app.declutter.FakePrefs
import app.declutter.domain.model.AppUpdate
import app.declutter.domain.model.Versions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepositoryTest {

    private val prefs = FakePrefs()
    private var now = 1_000_000_000L
    private var calls = 0
    private var answer: () -> AppUpdate = { AppUpdate("0.4.0", "${Versions.RELEASES_URL}/tag/v0.4.0") }

    private fun repo(current: String = "0.3.0") = UpdateRepository(prefs, current, fetchLatest = { calls++; answer() }, clock = { now })

    @Test
    fun `versions compare by number, not text`() {
        assertTrue(Versions.isNewer("0.10.0", "0.9.2"))
        assertTrue(Versions.isNewer("v1.0", "0.99.99"))
        assertTrue(Versions.isNewer("0.3.1", "0.3"))
        assertFalse(Versions.isNewer("0.3.0", "0.3.0"))
        assertFalse(Versions.isNewer("0.3.0-rc.1", "0.3.0"))
        assertFalse(Versions.isNewer("0.2.9", "0.3.0"))
    }

    @Test
    fun `only this repository's release pages are accepted`() {
        assertTrue(Versions.isReleasePage("${Versions.RELEASES_URL}/tag/v0.4.0"))
        assertTrue(Versions.isReleasePage(Versions.RELEASES_URL))
        assertFalse(Versions.isReleasePage("${Versions.RELEASES_URL}X"))
        assertFalse(Versions.isReleasePage("https://example.com/${Versions.RELEASES_URL}"))
        assertFalse(Versions.isReleasePage("${Versions.RELEASES_URL}/tag/v1?x=<script>"))
    }

    @Test
    fun `a newer release is offered and remembered`() = runTest {
        repo().checkNow()
        assertEquals("0.4.0", repo().state.value.available?.version)
    }

    @Test
    fun `checks at most once a day`() = runTest {
        val r = repo()
        r.checkIfDue()
        r.checkIfDue()
        assertEquals(1, calls)
        now += UpdateRepository.DAY_MS
        r.checkIfDue()
        assertEquals(2, calls)
    }

    @Test
    fun `switched off means no request and nothing offered`() = runTest {
        val r = repo()
        r.checkNow()
        r.setEnabled(false)
        now += 7 * UpdateRepository.DAY_MS
        r.checkIfDue()
        assertEquals(1, calls)
        assertNull(r.state.value.available)
        assertFalse(repo().state.value.enabled)
    }

    @Test
    fun `nothing is offered when already up to date`() = runTest {
        val r = repo(current = "0.4.0")
        r.checkNow()
        assertNull(r.state.value.available)
    }

    @Test
    fun `a failed check keeps the last answer and says why`() = runTest {
        val r = repo()
        r.checkNow()
        answer = { error("No connection") }
        r.checkNow()
        assertEquals("No connection", r.state.value.error)
        assertEquals("0.4.0", r.state.value.available?.version)
        assertFalse(r.state.value.checking)
    }
}

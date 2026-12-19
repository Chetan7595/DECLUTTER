package app.declutter.data.update

import android.content.SharedPreferences
import androidx.core.content.edit
import app.declutter.domain.model.AppUpdate
import app.declutter.domain.model.UpdateState
import app.declutter.domain.model.Versions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/**
 * Asks GitHub, at most once a day and only while the user leaves it on,
 * whether a newer Declutter is out. Nothing about the phone or its files is
 * sent, and nothing is downloaded or installed: the user gets a link.
 */
class UpdateRepository(
    private val prefs: SharedPreferences,
    currentVersion: String,
    private val fetchLatest: suspend () -> AppUpdate = ::fetchFromGitHub,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(read(currentVersion))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, on) }
        _state.update { it.copy(enabled = on) }
    }

    /** Checks if it's on and the last check is a day old or more. */
    suspend fun checkIfDue() {
        val s = _state.value
        if (s.enabled && clock() - (s.checkedAt ?: 0) >= DAY_MS) checkNow()
    }

    suspend fun checkNow() {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true, error = null) }
        try {
            val latest = fetchLatest()
            val now = clock()
            prefs.edit {
                putLong(KEY_CHECKED_AT, now)
                putString(KEY_VERSION, latest.version)
                putString(KEY_URL, latest.url)
            }
            _state.update { it.copy(latest = latest, checkedAt = now) }
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "No connection") }
        } finally {
            _state.update { it.copy(checking = false) }
        }
    }

    private fun read(currentVersion: String): UpdateState {
        val version = prefs.getString(KEY_VERSION, null)
        val url = prefs.getString(KEY_URL, null)
        return UpdateState(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            checkedAt = prefs.getLong(KEY_CHECKED_AT, 0).takeIf { it > 0 },
            latest = if (version != null && url != null) AppUpdate(version, url) else null,
            currentVersion = currentVersion,
        )
    }

    @Serializable
    private class Release(@SerialName("tag_name") val tag: String, @SerialName("html_url") val url: String)

    companion object {
        const val PREFS_NAME = "updates"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_CHECKED_AT = "checked_at"
        private const val KEY_VERSION = "latest_version"
        private const val KEY_URL = "latest_url"
        const val DAY_MS = 24L * 60 * 60 * 1000
        private const val LATEST_API = "https://api.github.com/repos/Chetan7595/DECLUTTER/releases/latest"
        private val json = Json { ignoreUnknownKeys = true }

        /** One GET to GitHub's public API, the same a browser makes when opening the releases page. */
        private suspend fun fetchFromGitHub(): AppUpdate = withContext(Dispatchers.IO) {
            val connection = URL(LATEST_API).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Declutter")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) error("GitHub answered ${connection.responseCode}")
                val release = json.decodeFromString<Release>(connection.inputStream.bufferedReader().use { it.readText() })
                require(Versions.isReleasePage(release.url)) { "Unexpected answer from GitHub" }
                AppUpdate(release.tag.removePrefix("v"), release.url)
            } finally {
                connection.disconnect()
            }
        }
    }
}

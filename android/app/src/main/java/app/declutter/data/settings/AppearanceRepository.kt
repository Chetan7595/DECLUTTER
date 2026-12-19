package app.declutter.data.settings

import android.content.SharedPreferences
import androidx.core.content.edit
import app.declutter.domain.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The theme the user picked; follows the system until they choose. */
class AppearanceRepository(private val prefs: SharedPreferences) {
    private val _theme = MutableStateFlow(read())
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME, mode.name) }
        _theme.value = mode
    }

    private fun read(): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: ThemeMode.SYSTEM

    companion object {
        const val PREFS_NAME = "appearance"
        private const val KEY_THEME = "theme"
    }
}

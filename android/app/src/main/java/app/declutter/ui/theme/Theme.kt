package app.declutter.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.declutter.domain.model.FileCategory

private val LightColors = lightColorScheme(
    primary = Color(0xFF0067C0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6FF),
    onPrimaryContainer = Color(0xFF001C3B),
    secondary = Color(0xFF0891B2),
    error = Color(0xFFC42B1C),
    background = Color(0xFFF1F3F7),
    onBackground = Color(0xFF16191F),
    surface = Color(0xFFF1F3F7),
    onSurface = Color(0xFF16191F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF8F9FB),
    surfaceContainerHigh = Color(0xFFECEEF3),
    onSurfaceVariant = Color(0xFF62697A),
    outlineVariant = Color(0xFFE2E5EC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF60AAFF),
    onPrimary = Color(0xFF0A1423),
    primaryContainer = Color(0xFF0F3A66),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF22D3EE),
    error = Color(0xFFFF786E),
    background = Color(0xFF14151A),
    onBackground = Color(0xFFECEEF3),
    surface = Color(0xFF14151A),
    onSurface = Color(0xFFECEEF3),
    surfaceContainerLowest = Color(0xFF1A1C22),
    surfaceContainerLow = Color(0xFF21232B),
    surfaceContainer = Color(0xFF1A1C22),
    surfaceContainerHigh = Color(0xFF2A2D36),
    onSurfaceVariant = Color(0xFF969CAC),
    outlineVariant = Color(0xFF323540),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
)

/** Status colours that Material 3 doesn't define. */
object StatusColors {
    val Good = Color(0xFF16A34A)
    val Warn = Color(0xFFD97706)
}

/** One colour per file category, the same as the Windows app. */
fun FileCategory.color(): Color = when (this) {
    FileCategory.VIDEOS -> Color(0xFFE8590C)
    FileCategory.PICTURES -> Color(0xFF2F9E44)
    FileCategory.AUDIO -> Color(0xFFAE3EC9)
    FileCategory.DOCUMENTS -> Color(0xFF1C7ED6)
    FileCategory.ARCHIVES -> Color(0xFFF59F00)
    FileCategory.APKS -> Color(0xFFE64980)
    FileCategory.APP_DATA -> Color(0xFF868E96)
    FileCategory.OTHER -> Color(0xFF5C7CFA)
}

/** Colours for folder boxes in the space map. */
val FolderPalette = listOf(
    Color(0xFF3B82F6), Color(0xFF10B981), Color(0xFFF59E0B), Color(0xFF8B5CF6), Color(0xFFEF4444),
    Color(0xFF06B6D4), Color(0xFFEC4899), Color(0xFF84CC16), Color(0xFFF97316), Color(0xFF6366F1),
)

@Composable
fun DeclutterTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = AppShapes,
        content = content,
    )
}

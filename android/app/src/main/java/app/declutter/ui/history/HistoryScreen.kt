package app.declutter.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.IconBadge
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.theme.StatusColors
import app.declutter.util.Format

@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    viewModel: HistoryViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    ScreenScaffold(title = "History", onBack = onBack) {
        if (state.entries.isEmpty()) {
            EmptyState(Icons.Outlined.History, "No clean-ups yet", "Everything Declutter removes or restores is listed here.")
            return@ScreenScaffold
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                SectionCard {
                    Text("Space freed so far", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Format.bytes(state.totalFreed), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = StatusColors.Good)
                }
            }
            items(state.entries, key = { it.time.toString() + it.action }) { entry ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(
                            when {
                                entry.action.startsWith("Restored") -> Icons.Outlined.Restore
                                entry.toTrash -> Icons.Outlined.DeleteOutline
                                else -> Icons.Outlined.DeleteForever
                            },
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.action, fontWeight = FontWeight.Medium)
                            Text(
                                "${Format.count(entry.files)} items" + if (entry.failed > 0) " · ${entry.failed} failed" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(Format.dateTime(entry.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (entry.bytes > 0) Text(Format.bytes(entry.bytes), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

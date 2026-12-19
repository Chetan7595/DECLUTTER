package app.declutter.ui.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.data.trash.TrashRepository
import app.declutter.domain.model.TrashEntry
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.ConfirmDialog
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.navigation.LocalSnackbar
import app.declutter.util.Format

private enum class PendingAction { DELETE_SELECTED, EMPTY_ALL }

@Composable
fun TrashScreen(
    onBack: () -> Unit,
    viewModel: TrashViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    var pending by remember { mutableStateOf<PendingAction?>(null) }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        viewModel.messageShown()
        snackbar.showSnackbar(message)
    }

    ScreenScaffold(
        title = "Declutter trash",
        onBack = onBack,
        actions = {
            if (state.entries.isNotEmpty()) TextButton(onClick = { pending = PendingAction.EMPTY_ALL }) { Text("Empty") }
        },
        bottomOverlay = {
            if (state.selected.isNotEmpty()) {
                Surface(shadowElevation = 12.dp, shape = MaterialTheme.shapes.large, modifier = Modifier.padding(12.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${state.selected.size} selected", style = MaterialTheme.typography.labelMedium)
                            Text(Format.bytes(state.selectedBytes), fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(onClick = { pending = PendingAction.DELETE_SELECTED }, enabled = !state.busy) { Text("Delete") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = viewModel::restoreSelected, enabled = !state.busy) { Text("Restore") }
                    }
                }
            }
        },
    ) {
        if (state.entries.isEmpty()) {
            EmptyState(Icons.Outlined.DeleteSweep, "Trash is empty", "Files you remove with Declutter wait here for 30 days before they're deleted for good.")
            return@ScreenScaffold
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${Format.plural(state.entries.size, "item")} · ${Format.bytes(state.totalBytes)}. Items are deleted for good after 30 days.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.selected.isEmpty()) {
                        TextButton(onClick = viewModel::selectAll) { Text("Select all") }
                    } else {
                        TextButton(onClick = viewModel::clearSelection) { Text("Clear") }
                    }
                }
            }
            items(state.entries, key = { it.id }) { entry ->
                TrashRow(entry, selected = entry.id in state.selected) { viewModel.toggle(entry.id) }
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }

    when (pending) {
        PendingAction.DELETE_SELECTED -> ConfirmDialog(
            title = "Delete ${Format.plural(state.selected.size, "item")} for good?",
            message = "${Format.bytes(state.selectedBytes)} will be deleted permanently. This can't be undone.",
            confirmLabel = "Delete",
            danger = true,
            onConfirm = {
                pending = null
                viewModel.deleteSelected()
            },
            onDismiss = { pending = null },
        )
        PendingAction.EMPTY_ALL -> ConfirmDialog(
            title = "Empty the trash?",
            message = "All ${Format.plural(state.entries.size, "item")} (${Format.bytes(state.totalBytes)}) will be deleted permanently. This can't be undone.",
            confirmLabel = "Empty trash",
            danger = true,
            onConfirm = {
                pending = null
                viewModel.emptyAll()
            },
            onDismiss = { pending = null },
        )
        null -> Unit
    }
}

@Composable
private fun TrashRow(entry: TrashEntry, selected: Boolean, onToggle: () -> Unit) {
    val daysLeft = ((entry.trashedAt + TrashRepository.DEFAULT_RETENTION_MS - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(onClick = onToggle)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f)) {
            Text(entry.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                entry.originalPath.substringBeforeLast('/').substringAfter("/emulated/0"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Removed ${Format.ago(entry.trashedAt)} · $daysLeft days left",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(Format.bytes(entry.size), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
    }
}

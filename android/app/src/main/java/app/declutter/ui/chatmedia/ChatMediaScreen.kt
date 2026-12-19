package app.declutter.ui.chatmedia

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import app.declutter.domain.model.ChatMediaFile
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.ConfirmDialog
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.LoadingState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.components.SelectionBar
import app.declutter.ui.components.Thumbnail
import app.declutter.ui.navigation.LocalSnackbar
import app.declutter.util.Format

@Composable
fun ChatMediaScreen(
    onBack: () -> Unit,
    viewModel: ChatMediaViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(state.lastResult) {
        val r = state.lastResult ?: return@LaunchedEffect
        viewModel.resultShown()
        snackbar.showSnackbar(
            "Moved ${Format.plural(r.removed, "file")} (${Format.bytes(r.freedBytes)}) to trash" +
                if (r.failed > 0) ", ${r.failed} couldn't be moved" else "",
        )
    }

    ScreenScaffold(
        title = "Chat media",
        onBack = onBack,
        actions = {
            IconButton(onClick = viewModel::rescan, enabled = !state.isScanning) { Icon(Icons.Outlined.Refresh, "Scan again") }
        },
        bottomOverlay = {
            SelectionBar(state.selected.size, state.selectedBytes, "Move to trash", state.busy, onAction = { confirming = true })
        },
    ) {
        when {
            !state.hasReport -> LoadingState("Looking for WhatsApp and Telegram media…")
            state.totalSize == 0L -> EmptyState(
                icon = Icons.Outlined.CheckCircle,
                title = "No chat media found",
                message = "Declutter looks in WhatsApp, WhatsApp Business and Telegram folders.",
                action = { OutlinedButton(onClick = viewModel::rescan) { Text("Scan again") } },
            )
            else -> ChatMediaList(state, viewModel)
        }
    }

    if (confirming) {
        ConfirmDialog(
            title = "Move ${Format.plural(state.selected.size, "file")} to trash?",
            message = "They disappear from the chats' media too. You can restore them from Declutter's trash for 30 days.",
            confirmLabel = "Move to trash",
            onConfirm = {
                confirming = false
                viewModel.moveSelectedToTrash()
            },
            onDismiss = { confirming = false },
        )
    }
}

@Composable
private fun ChatMediaList(state: ChatMediaUiState, viewModel: ChatMediaViewModel) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SectionCard {
                Text("${Format.bytes(state.totalSize)} of chat media", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Photos, videos and voice notes from chats pile up quickly. Pick what you no longer need.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.isScanning) Text("Updating…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (state.apps.size > 1) {
            item {
                ChipRow {
                    FilterChip(selected = state.filters.app == null, onClick = { viewModel.setApp(null) }, label = { Text("All apps") })
                    state.apps.forEach { app ->
                        FilterChip(selected = state.filters.app == app, onClick = { viewModel.setApp(app) }, label = { Text(app.label) })
                    }
                }
            }
        }
        item {
            ChipRow {
                FilterChip(selected = state.filters.type == null, onClick = { viewModel.setType(null) }, label = { Text("Everything") })
                state.types.forEach { (type, size) ->
                    FilterChip(
                        selected = state.filters.type == type,
                        onClick = { viewModel.setType(type) },
                        label = { Text("${type.label} · ${Format.bytes(size)}") },
                    )
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Format.plural(state.files.size, "file"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { viewModel.setSort(if (state.filters.sort == ChatSort.BIGGEST) ChatSort.OLDEST else ChatSort.BIGGEST) }) {
                    Text(if (state.filters.sort == ChatSort.BIGGEST) "Biggest first" else "Oldest first")
                }
                if (state.selected.isEmpty()) {
                    TextButton(onClick = { viewModel.selectOlderThan(90) }) { Text("Select 3+ months old") }
                } else {
                    TextButton(onClick = viewModel::clearSelection) { Text("Clear") }
                }
            }
        }
        items(state.files, key = { it.path }) { file ->
            ChatMediaRow(file, selected = file.path in state.selected, onToggle = { viewModel.toggle(file.path) }, onOpen = { viewModel.open(file.path) })
        }
        item { Spacer(Modifier.height(90.dp)) }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun ChatMediaRow(file: ChatMediaFile, selected: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.surfaceContainerLowest,
            )
            .clickable(onClick = onToggle)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Thumbnail(file.path, Modifier.size(52.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onOpen))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${file.app.label} · ${file.type.label} · ${if (file.sent) "Sent" else "Received"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(Format.ago(file.lastModified), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Text(Format.bytes(file.size), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
    }
}

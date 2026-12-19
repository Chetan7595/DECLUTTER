package app.declutter.ui.duplicates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.ConfirmDialog
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.FileRow
import app.declutter.ui.components.NeedsScanState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.components.SelectionBar
import app.declutter.ui.navigation.LocalSnackbar
import app.declutter.util.Format

@Composable
fun DuplicatesScreen(
    onScan: () -> Unit,
    viewModel: DuplicatesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(state.lastResult) {
        val r = state.lastResult ?: return@LaunchedEffect
        viewModel.resultShown()
        snackbar.showSnackbar("Moved ${Format.plural(r.removed, "copy", "copies")} (${Format.bytes(r.freedBytes)}) to trash")
    }

    ScreenScaffold(
        title = "Duplicate files",
        bottomOverlay = {
            SelectionBar(state.selected.size, state.selectedBytes, "Move to trash", state.busy, onAction = { confirming = true })
        },
    ) {
        val groups = state.groups
        when {
            !state.hasScan -> NeedsScanState(state.isScanning, onScan)
            state.searching -> SearchingCard(state.progress, viewModel::cancelSearch)
            groups == null -> EmptyState(
                icon = Icons.Outlined.ContentCopy,
                title = "Find identical files",
                message = "Declutter compares file contents, not just names, so only true copies are shown. Files of 1 MB or more are checked.",
                action = { Button(onClick = viewModel::search) { Text("Find duplicates") } },
            )
            groups.isEmpty() -> EmptyState(
                icon = Icons.Outlined.CheckCircle,
                title = "No duplicates",
                message = "Every file of 1 MB or more is unique.",
                action = { OutlinedButton(onClick = viewModel::search) { Text("Search again") } },
            )
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${Format.bytes(state.wastedBytes)} in extra copies", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(Format.plural(groups.size, "group"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (state.selected.isEmpty()) {
                            TextButton(onClick = viewModel::selectExtras) { Text("Keep oldest") }
                        } else {
                            TextButton(onClick = viewModel::clearSelection) { Text("Clear") }
                        }
                    }
                }
                itemsIndexed(groups, key = { _, g -> g.first().path }) { _, group ->
                    SectionCard {
                        Text(
                            "${group.size} copies · ${Format.bytes(group.first().size)} each",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        group.forEach { file ->
                            FileRow(file, selected = file.path in state.selected, onToggle = { viewModel.toggle(file.path) }, onOpen = { viewModel.open(file.path) })
                        }
                    }
                }
                item { Spacer(Modifier.height(90.dp)) }
            }
        }
    }

    if (confirming) {
        ConfirmDialog(
            title = "Move ${Format.plural(state.selected.size, "copy", "copies")} to trash?",
            message = "At least one copy of every file is always kept. You can restore from Declutter's trash for 30 days.",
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
private fun SearchingCard(progress: Float, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().then(Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        SectionCard {
            Text("Comparing files…", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Files with the same size are read and compared.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onCancel) { Text("Stop") }
        }
    }
}

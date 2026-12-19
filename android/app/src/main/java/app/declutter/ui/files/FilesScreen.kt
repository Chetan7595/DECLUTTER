package app.declutter.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.domain.model.FileCategory
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.ConfirmDialog
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.FileRow
import app.declutter.ui.components.NeedsScanState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SelectionBar
import app.declutter.ui.navigation.LocalSnackbar
import app.declutter.util.Format

@Composable
fun FilesScreen(
    onScan: () -> Unit,
    viewModel: FilesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(state.lastResult, state.openFailed) {
        val message = when {
            state.openFailed -> "No app on this phone can open that file."
            state.lastResult != null -> state.lastResult!!.let { r ->
                "Moved ${Format.plural(r.removed, "file")} (${Format.bytes(r.freedBytes)}) to trash" +
                    if (r.failed > 0) ", ${r.failed} failed" else ""
            }
            else -> return@LaunchedEffect
        }
        viewModel.messageShown()
        snackbar.showSnackbar(message)
    }

    ScreenScaffold(
        title = "Large & unused files",
        bottomOverlay = {
            SelectionBar(state.selected.size, state.selectedBytes, "Move to trash", state.busy, onAction = { confirming = true })
        },
    ) {
        if (!state.hasScan) {
            NeedsScanState(state.isScanning, onScan)
            return@ScreenScaffold
        }
        val f = state.filters
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(
                    value = f.search,
                    onValueChange = { viewModel.setFilters(f.copy(search = it)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    placeholder = { Text("Search by name or folder") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                ChipRow(AgeFilter.entries, f.age, { it.label }) { viewModel.setFilters(f.copy(age = it)) }
                ChipRow(SizeFilter.entries, f.size, { it.label }) { viewModel.setFilters(f.copy(size = it)) }
                ChipRow(listOf<FileCategory?>(null) + FileCategory.entries.filter { it != FileCategory.APP_DATA }, f.category, { it?.label ?: "All types" }) {
                    viewModel.setFilters(f.copy(category = it))
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${Format.plural(state.files.size, "file")} · ${Format.bytes(state.listedBytes)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.selected.isEmpty()) {
                        TextButton(onClick = viewModel::selectAll, enabled = state.files.isNotEmpty()) { Text("Select all") }
                    } else {
                        TextButton(onClick = viewModel::clearSelection) { Text("Clear") }
                    }
                }
            }
            if (state.files.isEmpty()) {
                item {
                    EmptyState(Icons.Outlined.CheckCircle, "Nothing here", "No files match these filters. Try a wider age or smaller size.")
                }
            }
            items(state.files, key = { it.path }) { file ->
                FileRow(file, selected = file.path in state.selected, onToggle = { viewModel.toggle(file.path) }, onOpen = { viewModel.open(file.path) })
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }

    if (confirming) {
        ConfirmDialog(
            title = "Move ${Format.plural(state.selected.size, "file")} to trash?",
            message = "${Format.bytes(state.selectedBytes)} will move to Declutter's trash. You can restore them for 30 days.",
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
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 2.dp)) {
        items(options.size) { i ->
            val option = options[i]
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

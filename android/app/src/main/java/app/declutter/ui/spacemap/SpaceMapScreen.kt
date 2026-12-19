package app.declutter.ui.spacemap

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.domain.model.FolderView
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.NeedsScanState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.components.UsageBar
import app.declutter.ui.theme.FolderPalette
import app.declutter.util.Format

@Composable
fun SpaceMapScreen(
    onScan: () -> Unit,
    viewModel: SpaceMapViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val folder = state.folder

    BackHandler(enabled = folder?.parentPath != null) { viewModel.up() }

    ScreenScaffold(
        title = "Space map",
        onBack = if (folder?.parentPath != null) ({ viewModel.up() }) else null,
    ) {
        if (folder == null) {
            NeedsScanState(state.isScanning, onScan)
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { OverviewCard(folder) }
                itemsIndexed(folder.entries, key = { _, e -> e.path + e.isFolder }) { i, entry ->
                    val color = FolderPalette[i % FolderPalette.size]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .clickable(enabled = entry.isFolder) { viewModel.open(entry.path) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (entry.isFolder) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                            contentDescription = null,
                            tint = color,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(entry.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(Format.bytes(entry.size), fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(6.dp))
                            UsageBar(if (folder.size > 0) entry.size.toFloat() / folder.size else 0f, color = color, height = 6.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${Format.plural(entry.files, "file")} · ${percent(entry.size, folder.size)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (entry.isFolder) {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = "Open", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Folder name, total and a stacked bar of its biggest parts. */
@Composable
private fun OverviewCard(folder: FolderView) {
    SectionCard {
        Text(folder.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(folder.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text("${Format.bytes(folder.size)} · ${Format.plural(folder.files, "file")}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            folder.entries.take(FolderPalette.size).forEachIndexed { i, entry ->
                val weight = if (folder.size > 0) entry.size.toFloat() / folder.size else 0f
                if (weight > 0.005f) {
                    Box(Modifier.weight(weight).fillMaxHeight().padding(end = 2.dp).background(FolderPalette[i]))
                }
            }
            val shown = folder.entries.take(FolderPalette.size).sumOf { it.size }
            val rest = if (folder.size > 0) (folder.size - shown).toFloat() / folder.size else 1f
            if (rest > 0.005f) Spacer(Modifier.weight(rest))
        }
        if (folder.entries.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("This folder is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun percent(part: Long, total: Long): String =
    if (total <= 0) "0%" else "${"%.1f".format(part * 100.0 / total)}%"

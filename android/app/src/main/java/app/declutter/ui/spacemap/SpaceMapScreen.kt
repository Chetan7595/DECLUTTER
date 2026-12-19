package app.declutter.ui.spacemap

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import app.declutter.util.Treemap
import kotlin.math.roundToInt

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
                item { OverviewCard(folder, onOpen = viewModel::open) }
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

/** Folder name, total and a treemap of its biggest parts; tap a folder box to open it. */
@Composable
private fun OverviewCard(folder: FolderView, onOpen: (String) -> Unit) {
    SectionCard {
        Text(folder.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(folder.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text("${Format.bytes(folder.size)} · ${Format.plural(folder.files, "file")}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        if (folder.entries.isEmpty()) {
            Text("This folder is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            TreemapView(folder, onOpen, Modifier.fillMaxWidth().height(200.dp))
        }
    }
}

@Composable
private fun TreemapView(folder: FolderView, onOpen: (String) -> Unit, modifier: Modifier) {
    val entries = folder.entries.take(TREEMAP_MAX_BOXES)
    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.small)) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val rects = remember(entries, width, height) { Treemap.layout(entries.map { it.size }, width, height) }
        val density = LocalDensity.current
        rects.forEach { r ->
            val entry = entries[r.index]
            val w = with(density) { r.width.toDp() }
            val h = with(density) { r.height.toDp() }
            Box(
                Modifier
                    .offset { IntOffset(r.x.roundToInt(), r.y.roundToInt()) }
                    .size(w, h)
                    .padding(1.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(FolderPalette[r.index % FolderPalette.size])
                    .clickable(enabled = entry.isFolder, onClickLabel = "Open ${entry.name}") { onOpen(entry.path) }
                    .padding(6.dp),
            ) {
                if (w > 56.dp && h > 34.dp) {
                    Column {
                        Text(entry.name, color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (h > 52.dp) {
                            Text(Format.bytes(entry.size), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** More boxes than this become too small to read or tap. */
private const val TREEMAP_MAX_BOXES = 24

private fun percent(part: Long, total: Long): String =
    if (total <= 0) "0%" else "${"%.1f".format(part * 100.0 / total)}%"

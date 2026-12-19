package app.declutter.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.domain.model.PhotoSignature
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.ConfirmDialog
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.components.SelectionBar
import app.declutter.ui.components.Thumbnail
import app.declutter.ui.navigation.LocalSnackbar
import app.declutter.ui.theme.StatusColors
import app.declutter.util.Format

@Composable
fun SimilarPhotosScreen(
    onBack: () -> Unit,
    viewModel: SimilarPhotosViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(state.lastResult) {
        val r = state.lastResult ?: return@LaunchedEffect
        viewModel.resultShown()
        snackbar.showSnackbar("Moved ${Format.plural(r.removed, "photo")} (${Format.bytes(r.freedBytes)}) to trash")
    }

    ScreenScaffold(
        title = "Similar photos",
        onBack = onBack,
        bottomOverlay = {
            SelectionBar(state.selected.size, state.selectedBytes, "Move to trash", state.busy, onAction = { confirming = true })
        },
    ) {
        val report = state.report
        when {
            state.isAnalyzing -> AnalyzingCard(state.done, state.total, viewModel::stop)
            report == null -> EmptyState(
                icon = Icons.Outlined.PhotoLibrary,
                title = "Find similar and blurry photos",
                message = "Declutter looks at every photo on your phone and groups burst shots and near-identical pictures. Nothing leaves your phone.",
                action = { Button(onClick = viewModel::start) { Text("Check my photos") } },
            )
            else -> PhotoResults(state, viewModel)
        }
    }

    if (confirming) {
        ConfirmDialog(
            title = "Move ${Format.plural(state.selected.size, "photo")} to trash?",
            message = if (state.tab == PhotoTab.SIMILAR) {
                "At least one photo of every group is always kept. You can restore from Declutter's trash for 30 days."
            } else {
                "You can restore them from Declutter's trash for 30 days."
            },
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
private fun PhotoResults(state: SimilarPhotosUiState, viewModel: SimilarPhotosViewModel) {
    val report = state.report ?: return
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = state.tab == PhotoTab.SIMILAR,
                    onClick = { viewModel.setTab(PhotoTab.SIMILAR) },
                    label = { Text("Similar · ${report.similar.size}") },
                )
                FilterChip(
                    selected = state.tab == PhotoTab.BLURRY,
                    onClick = { viewModel.setTab(PhotoTab.BLURRY) },
                    label = { Text("Blurry · ${report.blurry.size}") },
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = viewModel::start) { Text("Check again") }
            }
            Text(
                "${Format.plural(report.photosChecked, "photo")} checked",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (state.tab) {
            PhotoTab.SIMILAR -> {
                if (report.similar.isEmpty()) {
                    item { EmptyState(Icons.Outlined.CheckCircle, "No similar photos", "Every photo looks different enough to keep.") }
                } else {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${Format.bytes(state.similarExtraBytes)} in extra shots", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("The suggested photo to keep is the sharpest one.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (state.selected.isEmpty()) {
                                TextButton(onClick = viewModel::selectAllButBest) { Text("Keep best") }
                            } else {
                                TextButton(onClick = viewModel::clearSelection) { Text("Clear") }
                            }
                        }
                    }
                    items(report.similar, key = { it.first().path }) { group ->
                        SectionCard {
                            Text(
                                "${Format.plural(group.size, "similar photo")} · ${Format.bytes(group.sumOf { it.size })}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(8.dp))
                            PhotoGrid(group, best = group.first().path, state.selected, viewModel)
                        }
                    }
                }
            }
            PhotoTab.BLURRY -> {
                if (report.blurry.isEmpty()) {
                    item { EmptyState(Icons.Outlined.CheckCircle, "No blurry photos", "None of your camera photos look out of focus.") }
                } else {
                    item {
                        Text(
                            "These camera photos have very few sharp edges. Check each one: some are blurry on purpose.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item { SectionCard { PhotoGrid(report.blurry, best = null, state.selected, viewModel) } }
                }
            }
        }
        item { Spacer(Modifier.height(90.dp)) }
    }
}

@Composable
private fun PhotoGrid(photos: List<PhotoSignature>, best: String?, selected: Set<String>, viewModel: SimilarPhotosViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        photos.forEach { photo ->
            PhotoTile(
                photo,
                isBest = photo.path == best,
                selected = photo.path in selected,
                onToggle = { viewModel.toggle(photo.path) },
                onOpen = { viewModel.open(photo.path) },
            )
        }
    }
}

@Composable
private fun PhotoTile(photo: PhotoSignature, isBest: Boolean, selected: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Column(Modifier.width(96.dp)) {
        Box(
            Modifier
                .size(96.dp)
                .clip(MaterialTheme.shapes.medium)
                .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier)
                .clickable(onClick = onToggle),
        ) {
            Thumbnail(photo.path, Modifier.matchParentSize())
            SelectionMark(selected, Modifier.align(Alignment.TopStart).padding(6.dp))
            IconButton(onClick = onOpen, modifier = Modifier.align(Alignment.TopEnd).size(36.dp)) {
                Icon(
                    Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = "Open ${photo.name}",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), CircleShape).padding(4.dp).size(16.dp),
                )
            }
            if (isBest) {
                Text(
                    "Best",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(StatusColors.Good, MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Text(Format.bytes(photo.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A small round tick: the whole tile is the touch target, so this only shows the state. */
@Composable
private fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), CircleShape)
            .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun AnalyzingCard(done: Int, total: Int, onStop: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(32.dp))
        SectionCard {
            Text("Checking your photos…", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (total == 0) "Finding photos" else "$done of ${Format.plural(total, "photo")}. Photos checked before are skipped.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            if (total == 0) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onStop) { Text("Stop") }
        }
    }
}

package app.declutter.ui.cleanup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.data.system.StoragePermission
import app.declutter.domain.model.JunkCategory
import app.declutter.domain.model.JunkType
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.BeforeAfterCard
import app.declutter.ui.components.ConfirmDialog
import app.declutter.ui.components.IconBadge
import app.declutter.ui.components.LoadingState
import app.declutter.ui.components.Pill
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.components.SelectionBar
import app.declutter.ui.navigation.LocalSnackbar
import app.declutter.ui.theme.StatusColors
import app.declutter.util.Format

@Composable
fun CleanupScreen(
    onOpenTrash: () -> Unit,
    viewModel: CleanupViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(state.lastResult) {
        val result = state.lastResult ?: return@LaunchedEffect
        viewModel.resultShown()
        snackbar.showSnackbar(
            "Cleaned ${Format.plural(result.removed, "item")}, freed ${Format.bytes(result.freedBytes)}" +
                if (result.failed > 0) " (${result.failed} could not be removed)" else "",
        )
    }

    ScreenScaffold(
        title = "Junk files",
        actions = { IconButton(onClick = onOpenTrash) { Icon(Icons.Outlined.DeleteOutline, "Trash") } },
        bottomOverlay = {
            SelectionBar(
                count = state.selectedItems.toInt(),
                bytes = state.selectedBytes,
                actionLabel = "Clean",
                busy = state.cleaning,
                onAction = { confirming = true },
            )
        },
    ) {
        if (state.loading && state.categories.isEmpty()) {
            LoadingState("Looking for junk…")
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(
                        "Safe to remove. APK files go to Declutter's trash first; caches are rebuilt by Android when needed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.beforeAfter?.let { change ->
                    item { BeforeAfterCard(change, state.trashBytes) }
                }
                items(state.categories, key = { it.type }) { category ->
                    JunkRow(category, selected = category.type in state.selected, onToggle = { viewModel.toggle(category.type) })
                }
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Outlined.Settings, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Other apps' caches", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Android doesn't let apps clear each other's caches. Clear them in system storage settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = { StoragePermission.openStorageSettings(context) }) { Text("Open storage settings") }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    if (confirming) {
        val toTrash = JunkType.OLD_APKS in state.selected
        ConfirmDialog(
            title = "Clean ${Format.bytes(state.selectedBytes)}?",
            message = "Thumbnails and empty folders are removed for good (Android recreates thumbnails)." +
                if (toTrash) " APK files go to Declutter's trash, where you can restore them for 30 days." else "",
            confirmLabel = "Clean",
            onConfirm = {
                confirming = false
                viewModel.clean()
            },
            onDismiss = { confirming = false },
        )
    }
}

@Composable
private fun JunkRow(category: JunkCategory, selected: Boolean, onToggle: () -> Unit) {
    val enabled = category.items > 0
    SectionCard(Modifier.clickable(enabled = enabled, onClick = onToggle)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                when (category.type) {
                    JunkType.THUMBNAILS -> Icons.Outlined.Image
                    JunkType.OLD_APKS -> Icons.Outlined.Android
                    JunkType.EMPTY_FOLDERS -> Icons.Outlined.FolderOff
                },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // FlowRow moves the pill under a long title instead of squeezing it mid-word.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(category.title, fontWeight = FontWeight.SemiBold)
                    if (category.recommended && enabled) {
                        Pill("Recommended", StatusColors.Good)
                    }
                }
                Text(category.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        category.needsScan -> "Scan your storage to check"
                        !enabled -> "Nothing to clean"
                        category.size > 0 -> "${Format.bytes(category.size)} · ${Format.plural(category.items, "item")}"
                        else -> Format.plural(category.items, "item")
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Checkbox(checked = selected, onCheckedChange = { onToggle() }, enabled = enabled)
        }
    }
}

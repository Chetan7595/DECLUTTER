package app.declutter.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.DonutChart
import app.declutter.ui.components.IconBadge
import app.declutter.ui.components.SectionCard
import app.declutter.ui.components.UsageBar
import app.declutter.ui.navigation.Routes
import app.declutter.ui.update.UpdateBanner
import app.declutter.ui.theme.FolderPalette
import app.declutter.ui.theme.StatusColors
import app.declutter.ui.theme.color
import app.declutter.util.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenRoute: (String) -> Unit,
    viewModel: HomeViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Declutter", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { onOpenRoute(Routes.HISTORY) }) { Icon(Icons.Outlined.History, "History") }
                    IconButton(onClick = { onOpenRoute(Routes.TRASH) }) { Icon(Icons.Outlined.DeleteOutline, "Trash") }
                    IconButton(onClick = { onOpenRoute(Routes.SETTINGS) }) { Icon(Icons.Outlined.Settings, "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { UpdateBanner() }
            item { StorageCard(state) }
            item { ScanCard(state, viewModel::startScan, viewModel::cancelScan) }
            item { TrendCard(state.trend) }
            if (state.summary != null && !state.isScanning) {
                item { FreeableCard(state, onOpenRoute) }
                item { PhotosAndChatsCard(state, onOpenRoute) }
                item { CategoriesCard(state) }
                item { TopFoldersCard(state) { onOpenRoute(Routes.SPACE_MAP) } }
            } else if (!state.isScanning) {
                item { PhotosAndChatsCard(state, onOpenRoute) }
            }
        }
    }
}

@Composable
private fun StorageCard(state: HomeUiState) {
    val storage = state.storage
    val color = when {
        storage.usedFraction > 0.9f -> MaterialTheme.colorScheme.error
        storage.usedFraction > 0.75f -> StatusColors.Warn
        else -> MaterialTheme.colorScheme.primary
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Outlined.Storage)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Internal storage", fontWeight = FontWeight.SemiBold)
                Text("${Format.bytes(storage.freeBytes)} free of ${Format.bytes(storage.totalBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("${(storage.usedFraction * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = color)
        }
        Spacer(Modifier.height(14.dp))
        UsageBar(storage.usedFraction, color = color, height = 10.dp)
        Spacer(Modifier.height(6.dp))
        Text("${Format.bytes(storage.usedBytes)} used", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ScanCard(state: HomeUiState, onScan: () -> Unit, onCancel: () -> Unit) {
    SectionCard {
        when {
            state.isScanning -> {
                Text("Scanning your storage…", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Only reading: nothing is changed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
                Spacer(Modifier.height(12.dp))
                val p = state.progress
                Text(
                    "${Format.plural(p?.files ?: 0, "file")} · ${Format.bytes(p?.bytes ?: 0)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    p?.currentPath.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onCancel) { Text("Stop") }
            }
            state.summary == null -> {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    IconBadge(Icons.Outlined.Radar, size = 56.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Start with a scan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Declutter measures every folder and finds files you haven't touched in a long time.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Scan storage") }
                }
            }
            else -> {
                val s = state.summary
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Last scan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${Format.plural(s.totalFiles, "file")} · ${Format.bytes(s.totalSize)}", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${Format.dateTime(s.finishedAt)} · ${s.durationMs / 1000.0}s" + if (s.cancelled) " · stopped early" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = onScan) { Text("Rescan") }
                }
            }
        }
    }
}

@Composable
private fun FreeableCard(state: HomeUiState, onOpenRoute: (String) -> Unit) {
    SectionCard {
        Text("Space you could free", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (state.junkBytes == null) "…" else Format.bytes(state.freeableBytes),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Junk plus files unchanged for 6+ months. You review everything first.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        ShortcutRow(Icons.Outlined.AutoAwesome, "Junk files", state.junkBytes?.let(Format::bytes) ?: "Checking…") { onOpenRoute(Routes.CLEANUP) }
        ShortcutRow(
            Icons.Outlined.Schedule,
            "Unused for 6+ months",
            "${Format.bytes(state.summary?.unusedSize ?: 0)} · ${Format.plural(state.summary?.unusedFiles ?: 0, "file")}",
        ) { onOpenRoute(Routes.FILES) }
        ShortcutRow(Icons.Outlined.ContentCopy, "Duplicate files", "Find copies") { onOpenRoute(Routes.DUPLICATES) }
        if (state.trashItems > 0) {
            ShortcutRow(Icons.Outlined.DeleteOutline, "Declutter trash", "${Format.bytes(state.trashBytes)} · ${Format.plural(state.trashItems, "item")}") { onOpenRoute(Routes.TRASH) }
        }
    }
}

@Composable
private fun PhotosAndChatsCard(state: HomeUiState, onOpenRoute: (String) -> Unit) {
    SectionCard {
        Text("Photos, chats & apps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        ShortcutRow(
            Icons.Outlined.PhotoLibrary,
            "Similar & blurry photos",
            when (val groups = state.similarPhotoGroups) {
                null -> "Find burst shots and near-identical pictures"
                0 -> "No similar photos"
                else -> "${Format.plural(groups, "group")} · ${Format.bytes(state.similarExtraBytes)} in extra shots"
            },
        ) { onOpenRoute(Routes.SIMILAR_PHOTOS) }
        ShortcutRow(
            Icons.AutoMirrored.Outlined.Chat,
            "WhatsApp & Telegram media",
            state.chatMediaBytes?.let { Format.bytes(it) } ?: "Videos, photos and voice notes from chats",
        ) { onOpenRoute(Routes.CHAT_MEDIA) }
        ShortcutRow(
            Icons.Outlined.Apps,
            "App storage",
            "Which apps use the most space and cache",
        ) { onOpenRoute(Routes.APPS) }
        ShortcutRow(
            Icons.Outlined.Computer,
            "Connect to PC",
            "Move big videos and photos to your PC over Wi-Fi",
        ) { onOpenRoute(Routes.PC_LINK) }
    }
}

@Composable
private fun ShortcutRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun CategoriesCard(state: HomeUiState) {
    val summary = state.summary ?: return
    val cats = summary.categories.filter { it.size > 0 }.sortedByDescending { it.size }
    SectionCard {
        Text("What's using the space", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(130.dp), contentAlignment = Alignment.Center) {
                DonutChart(cats.map { it.size to it.category.color() }, Modifier.size(130.dp), thickness = 18.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Format.bytes(summary.totalSize), fontWeight = FontWeight.SemiBold)
                    Text("scanned", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cats.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(c.category.color()))
                        Spacer(Modifier.width(8.dp))
                        Text(c.category.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Format.bytes(c.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopFoldersCard(state: HomeUiState, onOpenMap: () -> Unit) {
    val view = state.topFolders ?: return
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Biggest folders", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                "Space map",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onOpenMap).padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        view.entries.take(5).forEachIndexed { i, entry ->
            Column(Modifier.padding(vertical = 6.dp)) {
                Row {
                    Text(entry.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Format.bytes(entry.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(5.dp))
                UsageBar(if (view.size > 0) entry.size.toFloat() / view.size else 0f, color = FolderPalette[i % FolderPalette.size], height = 6.dp)
            }
        }
    }
}

package app.declutter.ui.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.domain.model.AppSort
import app.declutter.domain.model.AppStorage
import app.declutter.domain.model.AppStorageReport
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.EmptyState
import app.declutter.ui.components.IconBadge
import app.declutter.ui.components.LoadingState
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppsScreen(
    onBack: () -> Unit,
    viewModel: AppsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Coming back from system settings: usage access may be on now, or a cache cleared.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    ScreenScaffold(
        title = "App storage",
        onBack = onBack,
        actions = {
            if (state.hasAccess == true) {
                IconButton(onClick = viewModel::refresh, enabled = !state.loading) { Icon(Icons.Outlined.Refresh, "Check again") }
            }
        },
    ) { padding ->
        val report = state.report
        when {
            state.hasAccess == null -> Unit
            state.hasAccess == false -> NeedsAccess(padding) { context.open(viewModel.usageAccessSettings()) }
            report == null -> LoadingState("Measuring your apps…")
            report.apps.isEmpty() -> EmptyState(Icons.Outlined.Apps, "No apps to show", "Android didn't report any app sizes.")
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Summary(report, state.loading) }
                item { SortChips(state.sort, viewModel::setSort) }
                items(state.apps, key = { it.packageName }) { app ->
                    AppRow(app, state.sort, viewModel::icon) { context.open(viewModel.appSettings(app.packageName)) }
                }
            }
        }
    }
}

@Composable
private fun NeedsAccess(padding: PaddingValues, onAllow: () -> Unit) {
    Column(Modifier.padding(padding)) {
        EmptyState(
            icon = Icons.Outlined.Apps,
            title = "See which apps use the most space",
            message = "Android shares other apps' sizes only after you turn on Usage access for Declutter. " +
                "On the next screen, find Declutter and switch it on. Declutter only reads sizes; it doesn't see what you do in other apps.",
            action = { Button(onClick = onAllow) { Text("Allow usage access") } },
        )
    }
}

@Composable
private fun Summary(report: AppStorageReport, refreshing: Boolean) {
    SectionCard {
        Text(
            "${Format.plural(report.apps.size, "app")} use ${Format.bytes(report.totalBytes)}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "${Format.bytes(report.cacheBytes)} of that is cache, which apps rebuild when needed.",
            style = MaterialTheme.typography.bodyMedium,
        )
        val worth = report.worthClearing()
        if (worth.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Worth clearing: " + worth.take(3).joinToString { "${it.label} (${Format.bytes(it.cacheBytes)})" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Android lets only you clear another app's cache. Tap an app, then Storage & cache → Clear cache. " +
                "Avoid Clear storage: it deletes the app's data and sign-ins.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (refreshing) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SortChips(sort: AppSort, onSort: (AppSort) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppSort.entries.forEach { s ->
            FilterChip(selected = s == sort, onClick = { onSort(s) }, label = { Text(s.label) })
        }
    }
}

@Composable
private fun AppRow(app: AppStorage, sort: AppSort, loadIcon: (String) -> android.graphics.drawable.Drawable?, onClick: () -> Unit) {
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, app.packageName) {
        value = withContext(Dispatchers.IO) { loadIcon(app.packageName)?.toBitmap(96, 96)?.asImageBitmap() }
    }
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                val bitmap = icon
                if (bitmap != null) Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp)) else IconBadge(Icons.Outlined.Apps)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "App ${size(app.appBytes)} · Data ${size(app.userDataBytes)} · Cache ${size(app.cacheBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                Format.bytes(
                    when (sort) {
                        AppSort.TOTAL -> app.totalBytes
                        AppSort.CACHE -> app.cacheBytes
                        AppSort.DATA -> app.userDataBytes
                    },
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** A size that never breaks between the number and its unit when the line wraps. */
private fun size(bytes: Long): String = Format.bytes(bytes).replace(' ', '\u00A0')

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // Some phones hide these settings pages; fall back to the main settings screen.
        startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

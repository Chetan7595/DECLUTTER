package app.declutter.ui.settings

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.domain.model.AlertSettings
import app.declutter.domain.model.ThemeMode
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.ui.theme.StatusColors
import app.declutter.util.Format
import app.declutter.ui.update.UpdatesCard
import app.declutter.widget.StorageWidget

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refresh() }
    // Android shows its permission prompt only until the user says no; after that
    // the system notification settings are the only way.
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    /** Turns a notification on, asking for permission first on Android 13+. */
    fun enable(apply: () -> Unit) {
        apply()
        if (!state.notificationsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedOnce) {
            askedOnce = true
            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val anyOn = state.settings.lowStorage || state.settings.weeklyReminder

    ScreenScaffold(title = "Settings", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (anyOn && !state.notificationsAllowed) {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NotificationsOff, null, tint = StatusColors.Warn)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Notifications are off", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Declutter can't show the alerts below until you allow notifications.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedOnce) {
                            askedOnce = true
                            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            return@OutlinedButton
                        }
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        context.startActivity(intent)
                    }) { Text("Allow notifications") }
                }
            }

            SectionCard {
                ToggleRow(
                    title = "Low storage alert",
                    text = "Checks once a day and tells you when free space drops below the level you pick.",
                    checked = state.settings.lowStorage,
                    onChange = { on -> if (on) enable { viewModel.setLowStorage(true) } else viewModel.setLowStorage(false) },
                )
                if (state.settings.lowStorage) {
                    Spacer(Modifier.height(12.dp))
                    Text("Alert when free space is below", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AlertSettings.THRESHOLDS.forEach { percent ->
                            FilterChip(
                                selected = state.settings.thresholdPercent == percent,
                                onClick = { viewModel.setThreshold(percent) },
                                label = { Text("$percent%") },
                            )
                        }
                    }
                    state.storage?.let { storage ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Now: ${Format.bytes(storage.freeBytes)} free (${state.freePercent}%)" +
                                if (state.isLowNow) " — below this level" else " — above this level",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.isLowNow) StatusColors.Warn else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            SectionCard {
                ToggleRow(
                    title = "Weekly clean-up reminder",
                    text = "Once a week, when the battery isn't low, Declutter scans your storage in the background " +
                        "and tells you how much you could free. Nothing is removed without you.",
                    checked = state.settings.weeklyReminder,
                    onChange = { on -> if (on) enable { viewModel.setWeeklyReminder(true) } else viewModel.setWeeklyReminder(false) },
                )
            }

            SectionCard {
                Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.theme == mode,
                            onClick = { viewModel.setTheme(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }

            val widgets = remember { AppWidgetManager.getInstance(context) }
            if (widgets?.isRequestPinAppWidgetSupported == true) {
                SectionCard {
                    Text("Home-screen widget", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Shows free space at a glance. Tap it to open Declutter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        widgets.requestPinAppWidget(ComponentName(context, StorageWidget::class.java), null, null)
                    }) { Text("Add to home screen") }
                }
            }

            UpdatesCard()

            Text(
                "Your files only leave your phone when you send them to your own PC with Connect to PC. Otherwise Declutter only goes online for the update check above, if it's on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun ToggleRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

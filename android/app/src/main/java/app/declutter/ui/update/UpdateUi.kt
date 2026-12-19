package app.declutter.ui.update

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.data.update.UpdateRepository
import app.declutter.domain.model.UpdateState
import app.declutter.domain.model.Versions
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.IconBadge
import app.declutter.ui.components.SectionCard
import app.declutter.util.Format
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class UpdateViewModel(private val repository: UpdateRepository) : ViewModel() {
    val state: StateFlow<UpdateState> = repository.state

    fun setEnabled(on: Boolean) {
        repository.setEnabled(on)
        if (on) viewModelScope.launch { repository.checkIfDue() }
    }

    fun checkNow() {
        viewModelScope.launch { repository.checkNow() }
    }
}

/** Shown at the top of Home when a newer Declutter is out. */
@Composable
fun UpdateBanner(viewModel: UpdateViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update = state.available ?: return
    val openPage = rememberOpenReleasePage()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Outlined.SystemUpdate)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Declutter ${update.version} is available", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "You have ${state.currentVersion}. Download the new APK and open it to update; your trash and settings are kept.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(onClick = { openPage(update.url) }) { Text("Open download page") }
    }
}

/** The Updates section of Settings. */
@Composable
fun UpdatesCard(viewModel: UpdateViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val openPage = rememberOpenReleasePage()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Check for new versions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Once a day Declutter asks GitHub whether a newer version is out. Nothing about your phone or your files is sent, " +
                        "and nothing is installed without you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = state.enabled, onCheckedChange = viewModel::setEnabled)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "You have version ${state.currentVersion}" + (state.checkedAt?.let { " · last checked ${Format.dateTime(it)}" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
        )
        val available = state.available
        when {
            available != null -> Text("Version ${available.version} is available.", color = MaterialTheme.colorScheme.primary)
            state.error != null -> Text("Couldn't check: ${state.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            state.checkedAt != null && !state.checking -> Text("You're up to date.", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (available != null) Button(onClick = { openPage(available.url) }) { Text("Get ${available.version}") }
            OutlinedButton(onClick = viewModel::checkNow, enabled = !state.checking) {
                if (state.checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Check now")
            }
        }
    }
}

@Composable
private fun rememberOpenReleasePage(): (String) -> Unit {
    val context = LocalContext.current
    return { url ->
        // Only this repository's pages; anything else from the network is ignored.
        val target = if (Versions.isReleasePage(url)) url else Versions.RELEASES_URL
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, target.toUri()))
        } catch (e: ActivityNotFoundException) {
            // No browser installed: nothing sensible to do.
        }
    }
}

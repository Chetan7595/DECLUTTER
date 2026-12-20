package app.declutter.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.declutter.data.link.LinkState
import app.declutter.data.link.PhoneLinkServer
import app.declutter.ui.AppViewModelProvider
import app.declutter.ui.components.IconBadge
import app.declutter.ui.components.ScreenScaffold
import app.declutter.ui.components.SectionCard
import app.declutter.util.Format
import kotlinx.coroutines.flow.StateFlow

/** Keeps the PC link running exactly as long as this screen is open. */
class LinkViewModel(private val server: PhoneLinkServer) : ViewModel() {
    val state: StateFlow<LinkState> = server.state

    init {
        server.start(viewModelScope)
    }

    fun answer(allow: Boolean) = server.answer(allow)

    override fun onCleared() {
        server.stop()
    }
}

@Composable
fun LinkScreen(onBack: () -> Unit, viewModel: LinkViewModel = viewModel(factory = AppViewModelProvider.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    KeepScreenOn()

    state.request?.let { req ->
        AlertDialog(
            onDismissRequest = {},
            icon = { IconBadge(Icons.Outlined.Computer) },
            title = { Text("Connect to ${req.pcName}?") },
            text = {
                Column {
                    Text("Allow only if your PC shows this number:")
                    Spacer(Modifier.height(8.dp))
                    Text(req.check, fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "The PC will see your storage and can copy photos and videos. Anything it moves goes to Declutter's trash on the phone, " +
                            "so you can get it back for 30 days.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { Button(onClick = { viewModel.answer(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { viewModel.answer(false) }) { Text("Don't allow") } },
        )
    }

    ScreenScaffold(title = "Connect to PC", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(if (state.connectedTo != null) Icons.Outlined.CheckCircle else Icons.Outlined.Computer)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                state.error != null -> "Couldn't start"
                                state.connectedTo != null -> "Connected to ${state.connectedTo}"
                                state.running -> "Waiting for your PC"
                                else -> "Starting…"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            state.error ?: "In Declutter on your PC, open Phone. Both need to be on the same Wi-Fi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (state.running) {
                SectionCard {
                    Text("Phone", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(state.phoneName, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Text("Pairing code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(state.pairingCode, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text(
                        "The PC asks for it the first time, to be sure it's talking to this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Address", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.addresses.isEmpty()) {
                        Text("Not on a network. Connect to Wi-Fi.", color = MaterialTheme.colorScheme.error)
                    } else {
                        state.addresses.forEach { Text(it, fontFamily = FontFamily.Monospace) }
                        Text(
                            "Only needed if the PC doesn't find the phone by itself.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (state.sentFiles > 0 || state.movedFiles > 0) {
                SectionCard {
                    Text("This session", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Sent ${Format.plural(state.sentFiles, "file")} (${Format.bytes(state.sentBytes)})")
                    if (state.movedFiles > 0) {
                        Text("Moved ${Format.plural(state.movedFiles, "file")} to the trash after the PC checked them, freeing ${Format.bytes(state.freedBytes)}")
                    }
                }
            }

            Text(
                "The connection is encrypted and only works while this screen is open. Leaving it disconnects the PC.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** Big copies take a while; don't let the phone sleep and drop the connection. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

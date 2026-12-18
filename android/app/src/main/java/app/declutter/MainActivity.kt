package app.declutter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.declutter.data.system.StoragePermission
import app.declutter.ui.navigation.DeclutterNavHost
import app.declutter.ui.permission.PermissionScreen
import app.declutter.ui.theme.DeclutterTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DeclutterTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    val context = LocalContext.current
                    var granted by rememberSaveable { mutableStateOf(StoragePermission.isGranted(context)) }

                    // The "All files access" switch lives in system settings: re-check on return.
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        val now = StoragePermission.isGranted(context)
                        if (now && !granted) (application as DeclutterApp).onStorageAccessGranted()
                        granted = now
                    }

                    if (granted) {
                        DeclutterNavHost()
                    } else {
                        PermissionScreen(onGranted = {
                            granted = true
                            (application as DeclutterApp).onStorageAccessGranted()
                        })
                    }
                }
            }
        }
    }
}

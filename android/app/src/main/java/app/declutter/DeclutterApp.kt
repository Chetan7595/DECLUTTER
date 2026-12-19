package app.declutter

import android.app.Application
import app.declutter.data.alerts.AlertScheduler
import app.declutter.data.system.StoragePermission
import app.declutter.di.AppContainer
import kotlinx.coroutines.launch

class DeclutterApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.applicationScope.launch { container.historyRepository.load() }
        container.applicationScope.launch {
            container.storageHistory.load()
            container.onStorageChanged()
        }
        if (StoragePermission.isGranted(this)) onStorageAccessGranted()
        AlertScheduler.sync(this, container.alertSettings.settings.value)
        container.applicationScope.launch { container.updates.checkIfDue() }
    }

    /** Loads the trash and clears items older than 30 days once storage can be read. */
    fun onStorageAccessGranted() {
        container.applicationScope.launch {
            container.trashRepository.load()
            container.trashRepository.purgeExpired()
        }
    }
}

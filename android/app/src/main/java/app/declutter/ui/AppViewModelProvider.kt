package app.declutter.ui

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.declutter.DeclutterApp
import app.declutter.data.alerts.AlertScheduler
import app.declutter.ui.apps.AppsViewModel
import app.declutter.ui.chatmedia.ChatMediaViewModel
import app.declutter.ui.cleanup.CleanupViewModel
import app.declutter.ui.duplicates.DuplicatesViewModel
import app.declutter.ui.files.FilesViewModel
import app.declutter.ui.history.HistoryViewModel
import app.declutter.ui.home.HomeViewModel
import app.declutter.ui.photos.SimilarPhotosViewModel
import app.declutter.ui.settings.SettingsViewModel
import app.declutter.ui.spacemap.SpaceMapViewModel
import app.declutter.ui.link.LinkViewModel
import app.declutter.ui.trash.TrashViewModel
import app.declutter.ui.update.UpdateViewModel

/** Creates every ViewModel with its dependencies from [app.declutter.di.AppContainer]. */
object AppViewModelProvider {
    val Factory = viewModelFactory {
        initializer {
            val c = app().container
            HomeViewModel(
                c.scanRepository, c.storageInfo, c.junkRepository, c.trashRepository, c.chatMediaRepository, c.photoRepository,
                c.storageHistory, c::onStorageChanged,
            )
        }
        initializer { SpaceMapViewModel(app().container.scanRepository) }
        initializer {
            val c = app().container
            CleanupViewModel(c.junkRepository, c.cleanJunk, c.trashRepository, c.scanRepository, c.storageInfo, c::onStorageChanged)
        }
        initializer {
            val c = app().container
            FilesViewModel(c.scanRepository, c.moveToTrash, c.fileOpener)
        }
        initializer {
            val c = app().container
            DuplicatesViewModel(c.scanRepository, c.duplicateFinder, c.moveToTrash, c.fileOpener)
        }
        initializer {
            val c = app().container
            TrashViewModel(c.trashRepository, c.emptyTrash, c.historyRepository, c::onStorageChanged)
        }
        initializer { HistoryViewModel(app().container.historyRepository) }
        initializer {
            val c = app().container
            ChatMediaViewModel(c.chatMediaRepository, c.moveToTrash, c.fileOpener)
        }
        initializer {
            val app = app()
            val c = app.container
            SettingsViewModel(c.alertSettings, c.storageInfo, c.storageNotifier, c.appearance) { AlertScheduler.sync(app, it, checkNow = true) }
        }
        initializer {
            val c = app().container
            SimilarPhotosViewModel(c.photoRepository, c.moveToTrash, c.fileOpener)
        }
        initializer { UpdateViewModel(app().container.updates) }
        initializer { LinkViewModel(app().container.phoneLink) }
        initializer { AppsViewModel(app().container.appStorage) }
    }
}

private fun CreationExtras.app(): DeclutterApp = this[AndroidViewModelFactory.APPLICATION_KEY] as DeclutterApp

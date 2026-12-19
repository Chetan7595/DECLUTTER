package app.declutter.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.declutter.ui.apps.AppsScreen
import app.declutter.ui.chatmedia.ChatMediaScreen
import app.declutter.ui.cleanup.CleanupScreen
import app.declutter.ui.duplicates.DuplicatesScreen
import app.declutter.ui.files.FilesScreen
import app.declutter.ui.history.HistoryScreen
import app.declutter.ui.home.HomeScreen
import app.declutter.ui.link.LinkScreen
import app.declutter.ui.photos.SimilarPhotosScreen
import app.declutter.ui.settings.SettingsScreen
import app.declutter.ui.spacemap.SpaceMapScreen
import app.declutter.ui.trash.TrashScreen

/** Routes of every screen. */
object Routes {
    const val HOME = "home"
    const val SPACE_MAP = "space_map"
    const val CLEANUP = "cleanup"
    const val FILES = "files"
    const val DUPLICATES = "duplicates"
    const val TRASH = "trash"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val CHAT_MEDIA = "chat_media"
    const val SIMILAR_PHOTOS = "similar_photos"
    const val APPS = "apps"
    const val PC_LINK = "pc_link"
}

private data class TopLevel(val route: String, val label: String, val icon: ImageVector)

private val topLevel = listOf(
    TopLevel(Routes.HOME, "Home", Icons.Outlined.Dashboard),
    TopLevel(Routes.SPACE_MAP, "Space", Icons.Outlined.PieChart),
    TopLevel(Routes.CLEANUP, "Junk", Icons.Outlined.AutoAwesome),
    TopLevel(Routes.FILES, "Files", Icons.Outlined.FolderOpen),
    TopLevel(Routes.DUPLICATES, "Duplicates", Icons.Outlined.ContentCopy),
)

/** Snackbar shared by all screens for short results such as "Moved 3 files". */
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("No SnackbarHostState provided") }

@Composable
fun DeclutterNavHost() {
    val navController = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination

    fun navigateTopLevel(route: String) = navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    CompositionLocalProvider(LocalSnackbar provides snackbar) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    topLevel.forEach { item ->
                        NavigationBarItem(
                            selected = destination?.hierarchy?.any { it.route == item.route } == true,
                            onClick = { navigateTopLevel(item.route) },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label) },
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(navController, startDestination = Routes.HOME, modifier = Modifier.padding(padding)) {
                composable(Routes.HOME) {
                    HomeScreen(
                        onOpenRoute = { route ->
                            if (topLevel.any { it.route == route }) navigateTopLevel(route) else navController.navigate(route)
                        },
                    )
                }
                composable(Routes.SPACE_MAP) { SpaceMapScreen(onScan = { navigateTopLevel(Routes.HOME) }) }
                composable(Routes.CLEANUP) { CleanupScreen(onOpenTrash = { navController.navigate(Routes.TRASH) }) }
                composable(Routes.FILES) { FilesScreen(onScan = { navigateTopLevel(Routes.HOME) }) }
                composable(Routes.DUPLICATES) { DuplicatesScreen(onScan = { navigateTopLevel(Routes.HOME) }) }
                composable(Routes.TRASH) { TrashScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.HISTORY) { HistoryScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.SETTINGS) { SettingsScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.CHAT_MEDIA) { ChatMediaScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.SIMILAR_PHOTOS) { SimilarPhotosScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.APPS) { AppsScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.PC_LINK) { LinkScreen(onBack = { navController.popBackStack() }) }
            }
        }
    }
}

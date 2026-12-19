package app.declutter.data.apps

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri
import app.declutter.domain.model.AppStorage
import app.declutter.domain.model.AppStorageReport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads how much space each app uses. Android only shares other apps' sizes
 * after the user turns on "Usage access" for Declutter, and it never lets one
 * app clear another app's cache: the user does that on the app's settings page.
 */
class AppStorageRepository(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val packageManager: PackageManager get() = context.packageManager

    /** True once the user has allowed usage access in system settings. */
    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        // Both calls are marked deprecated in the newest SDK but remain the way to read this setting.
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Apps that appear in the launcher, with their sizes. Apps that can't be measured are left out. */
    suspend fun load(): AppStorageReport = withContext(ioDispatcher) {
        val stats = context.getSystemService(StorageStatsManager::class.java)
        val user = Process.myUserHandle()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.distinct()
        val apps = packages.mapNotNull { pkg ->
            try {
                val info: ApplicationInfo = packageManager.getApplicationInfo(pkg, 0)
                val s = stats.queryStatsForPackage(info.storageUuid, pkg, user)
                AppStorage(
                    packageName = pkg,
                    label = packageManager.getApplicationLabel(info).toString(),
                    appBytes = s.appBytes,
                    dataBytes = s.dataBytes,
                    cacheBytes = s.cacheBytes,
                )
            } catch (e: Exception) {
                null // uninstalled meanwhile, or not allowed: leave it out
            }
        }
        AppStorageReport(apps)
    }

    fun icon(packageName: String): Drawable? = try {
        packageManager.getApplicationIcon(packageName)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** Opens the system page where the user turns on usage access for Declutter. */
    fun usageAccessSettings(): Intent {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        // Android 10+ can open Declutter's own entry directly; older versions show the list.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) intent.data = "package:${context.packageName}".toUri()
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Opens an app's system settings page, where "Storage & cache" has the Clear cache button. */
    fun appSettings(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

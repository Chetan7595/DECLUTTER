package app.declutter.data.storage

import android.os.StatFs
import app.declutter.domain.model.StorageInfo
import java.io.File

/** Total and free space of the device's internal shared storage. */
class StorageInfoProvider(private val root: File) {
    fun read(): StorageInfo = try {
        val stat = StatFs(root.absolutePath)
        StorageInfo(totalBytes = stat.totalBytes, freeBytes = stat.availableBytes)
    } catch (e: IllegalArgumentException) {
        StorageInfo(totalBytes = 0, freeBytes = 0)
    }
}

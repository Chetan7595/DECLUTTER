package app.declutter.data.storage

import java.io.File

/**
 * Absolute path with `/` separators. Same as [File.getAbsolutePath] on Android;
 * keeps path logic identical when unit tests run on a Windows JVM.
 */
val File.unixPath: String get() = absolutePath.replace('\\', '/')

/**
 * Decides what Declutter may ever offer to remove.
 *
 * Every delete or move goes through [isRemovable], so a bug in the UI can never
 * reach app data, hidden folders or anything outside shared storage.
 */
class SafetyRules(storageRoot: File, trashDir: File) {

    private val rootPath = storageRoot.unixPath.trimEnd('/')
    private val trashPath = trashDir.unixPath.trimEnd('/')

    /** Path parts below the storage root, or null if the path is outside it or not normalised. */
    fun segmentsOf(file: File): List<String>? {
        val path = file.unixPath.trimEnd('/')
        if (path == rootPath) return emptyList()
        if (!path.startsWith("$rootPath/")) return null
        val segments = path.substring(rootPath.length + 1).split('/').filter { it.isNotEmpty() }
        if (segments.any { it == "." || it == ".." }) return null
        return segments
    }

    fun isTrash(file: File): Boolean {
        val path = file.unixPath.trimEnd('/')
        return path == trashPath || path.startsWith("$trashPath/")
    }

    /** App-owned storage (`Android/data`, `Android/obb`, `Android/media`) or anything outside shared storage. */
    fun isProtected(file: File): Boolean {
        val segments = segmentsOf(file) ?: return true
        return segments.firstOrNull()?.equals(PROTECTED_TOP_FOLDER, ignoreCase = true) == true
    }

    /** Inside a hidden folder or itself hidden (name starts with a dot). */
    fun isHidden(file: File): Boolean = segmentsOf(file)?.any { it.startsWith(".") } ?: true

    /** May appear in clean-up lists (does not touch the disk). */
    fun isCandidate(file: File): Boolean {
        val segments = segmentsOf(file) ?: return false
        return segments.isNotEmpty() &&
            !segments.first().equals(PROTECTED_TOP_FOLDER, ignoreCase = true) &&
            segments.none { it.startsWith(".") } &&
            !isTrash(file)
    }

    /** Final check before a file is moved or deleted. */
    fun isRemovable(file: File): Boolean = isCandidate(file) && file.isFile

    /**
     * A folder that may be deleted when empty. Android's standard top-level folders
     * (DCIM, Documents, Ringtones…) are kept even when empty, because apps expect them.
     */
    fun isRemovableFolder(dir: File): Boolean {
        val segments = segmentsOf(dir) ?: return false
        if (segments.size == 1 && STANDARD_FOLDERS.any { it.equals(segments[0], ignoreCase = true) }) return false
        return isCandidate(dir)
    }

    private companion object {
        const val PROTECTED_TOP_FOLDER = "Android"

        /** Public directories from android.os.Environment.DIRECTORY_*. */
        val STANDARD_FOLDERS = listOf(
            "Alarms", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music",
            "Notifications", "Pictures", "Podcasts", "Recordings", "Ringtones",
        )
    }
}

package app.declutter.domain.model

/** What kind of file something is, decided by its extension. */
enum class FileCategory(val label: String) {
    VIDEOS("Videos"),
    PICTURES("Pictures"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    ARCHIVES("Archives"),
    APKS("App installers"),
    APP_DATA("App & system data"),
    OTHER("Other");

    companion object {
        private val byExtension: Map<String, FileCategory> = buildMap {
            listOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "3gp", "mpg", "mpeg")
                .forEach { put(it, VIDEOS) }
            listOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "dng", "raw", "tif", "tiff", "svg")
                .forEach { put(it, PICTURES) }
            listOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "amr", "wma", "mid")
                .forEach { put(it, AUDIO) }
            listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "csv", "md", "epub")
                .forEach { put(it, DOCUMENTS) }
            listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "img")
                .forEach { put(it, ARCHIVES) }
            listOf("apk", "apks", "xapk", "apkm", "obb")
                .forEach { put(it, APKS) }
        }

        /** Category for a file name such as `holiday.MP4`; [OTHER] when unknown. */
        fun fromFileName(name: String): FileCategory {
            val dot = name.lastIndexOf('.')
            if (dot <= 0 || dot == name.length - 1) return OTHER
            return byExtension[name.substring(dot + 1).lowercase()] ?: OTHER
        }
    }
}

package app.declutter.domain.model

/**
 * Space one installed app uses, as Android reports it.
 *
 * @property appBytes the app itself (its install files)
 * @property dataBytes everything the app stores, cache included
 * @property cacheBytes the part of [dataBytes] Android can delete safely
 */
data class AppStorage(
    val packageName: String,
    val label: String,
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
) {
    val totalBytes: Long get() = appBytes + dataBytes

    /** Data without the cache: settings, downloads, offline files, accounts. */
    val userDataBytes: Long get() = (dataBytes - cacheBytes).coerceAtLeast(0)
}

enum class AppSort(val label: String) {
    TOTAL("Biggest"),
    CACHE("Most cache"),
    DATA("Most data"),
}

/** Every app plus totals, for the App storage screen. */
data class AppStorageReport(val apps: List<AppStorage>) {
    val totalBytes: Long = apps.sumOf { it.totalBytes }
    val cacheBytes: Long = apps.sumOf { it.cacheBytes }

    /** Apps in the chosen order; ties go by name so the list doesn't jump. */
    fun sorted(sort: AppSort): List<AppStorage> {
        val key: (AppStorage) -> Long = when (sort) {
            AppSort.TOTAL -> AppStorage::totalBytes
            AppSort.CACHE -> AppStorage::cacheBytes
            AppSort.DATA -> AppStorage::userDataBytes
        }
        return apps.sortedWith(compareByDescending(key).thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    /** Apps holding at least [minBytes] of cache, biggest first: the ones worth clearing. */
    fun worthClearing(minBytes: Long = WORTH_CLEARING_BYTES): List<AppStorage> =
        apps.filter { it.cacheBytes >= minBytes }.sortedByDescending { it.cacheBytes }

    companion object {
        const val WORTH_CLEARING_BYTES = 50L * 1024 * 1024
    }
}

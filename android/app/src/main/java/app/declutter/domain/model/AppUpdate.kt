package app.declutter.domain.model

/** A published Declutter release. */
data class AppUpdate(val version: String, val url: String)

object Versions {
    /** Where Declutter is published; the update check only ever opens pages here. */
    const val RELEASES_URL = "https://github.com/Chetan7595/DECLUTTER/releases"

    /** True if [a] is newer than [b]: "0.10.0" is newer than "0.9.2". A leading "v" and a "-suffix" are ignored. */
    fun isNewer(a: String, b: String): Boolean {
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** Only this repository's release pages, so a bad answer from the network can't open another link. */
    fun isReleasePage(url: String): Boolean {
        val rest = url.removePrefix(RELEASES_URL)
        if (rest == url) return false
        return (rest.isEmpty() || rest.startsWith("/")) && rest.all { it.isLetterOrDigit() && it.code < 128 || it in "/._-" }
    }

    private fun parts(v: String): List<Int> =
        v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
}

data class UpdateState(
    val enabled: Boolean = true,
    /** When GitHub was last asked, epoch milliseconds; null if never. */
    val checkedAt: Long? = null,
    val latest: AppUpdate? = null,
    val checking: Boolean = false,
    val error: String? = null,
    val currentVersion: String = "",
) {
    /** A newer release than this one, if there is one and checking is on. */
    val available: AppUpdate?
        get() = latest?.takeIf { enabled && Versions.isNewer(it.version, currentVersion) }
}

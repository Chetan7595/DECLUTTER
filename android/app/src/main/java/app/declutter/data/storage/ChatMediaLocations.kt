package app.declutter.data.storage

import app.declutter.domain.model.ChatApp

/**
 * Where messaging apps keep received and sent media, relative to shared storage.
 *
 * Since Android 11 these live under `Android/media/<package>`, which Declutter otherwise
 * never touches. Only these exact folders are opened up, through [SafetyRules.isChatMedia].
 */
object ChatMediaLocations {

    data class Root(val app: ChatApp, val segments: List<String>) {
        val relativePath: String get() = segments.joinToString("/")
    }

    val roots: List<Root> = listOf(
        Root(ChatApp.WHATSAPP, listOf("Android", "media", "com.whatsapp", "WhatsApp", "Media")),
        Root(ChatApp.WHATSAPP, listOf("WhatsApp", "Media")),
        Root(ChatApp.WHATSAPP_BUSINESS, listOf("Android", "media", "com.whatsapp.w4b", "WhatsApp Business", "Media")),
        Root(ChatApp.WHATSAPP_BUSINESS, listOf("WhatsApp Business", "Media")),
        Root(ChatApp.TELEGRAM, listOf("Android", "media", "org.telegram.messenger", "Telegram")),
        Root(ChatApp.TELEGRAM, listOf("Android", "media", "org.telegram.messenger.web", "Telegram")),
        Root(ChatApp.TELEGRAM, listOf("Telegram")),
    )

    /** WhatsApp keeps statuses you viewed here; the only hidden folder Declutter may clean. */
    const val STATUSES_FOLDER = ".Statuses"

    /** The root that [segments] (a path below shared storage) is inside, or null. */
    fun rootOf(segments: List<String>): Root? = roots.firstOrNull { root ->
        segments.size > root.segments.size &&
            root.segments.indices.all { segments[it].equals(root.segments[it], ignoreCase = true) }
    }
}

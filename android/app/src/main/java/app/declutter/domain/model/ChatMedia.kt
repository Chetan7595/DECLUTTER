package app.declutter.domain.model

enum class ChatApp(val label: String, internal val folderPrefix: String) {
    WHATSAPP("WhatsApp", "WhatsApp "),
    WHATSAPP_BUSINESS("WhatsApp Business", "WhatsApp Business "),
    TELEGRAM("Telegram", "Telegram "),
}

enum class ChatMediaType(val label: String) {
    VIDEOS("Videos"),
    IMAGES("Images"),
    VOICE_NOTES("Voice notes"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    GIFS("GIFs"),
    STICKERS("Stickers"),
    STATUSES("Viewed statuses"),
    OTHER("Other"),
}

/** One media file received or sent through a messaging app. */
data class ChatMediaFile(
    val path: String,
    val name: String,
    val size: Long,
    /** Epoch milliseconds. */
    val lastModified: Long,
    val app: ChatApp,
    val type: ChatMediaType,
    /** True for copies of media you sent (WhatsApp keeps them in a "Sent" folder). */
    val sent: Boolean,
)

data class ChatMediaReport(
    /** Biggest first. */
    val files: List<ChatMediaFile>,
    val finishedAt: Long,
) {
    val totalSize: Long get() = files.sumOf { it.size }
    val apps: List<ChatApp> get() = files.map { it.app }.distinct().sortedBy { it.ordinal }
}

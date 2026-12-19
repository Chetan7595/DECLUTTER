package app.declutter.data.chat

import app.declutter.data.storage.ChatMediaLocations
import app.declutter.data.storage.SafetyRules
import app.declutter.data.storage.unixPath
import app.declutter.domain.model.ChatApp
import app.declutter.domain.model.ChatMediaFile
import app.declutter.domain.model.ChatMediaReport
import app.declutter.domain.model.ChatMediaType
import app.declutter.domain.model.FileCategory
import java.io.File

/** Lists every media file in WhatsApp, WhatsApp Business and Telegram folders. */
class ChatMediaScanner(
    private val storageRoot: File,
    private val rules: SafetyRules,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    fun scan(isCancelled: () -> Boolean = { false }): ChatMediaReport {
        val files = mutableListOf<ChatMediaFile>()
        for (root in ChatMediaLocations.roots) {
            val dir = File(storageRoot, root.relativePath)
            if (!dir.isDirectory) continue
            dir.walkTopDown()
                .onEnter { d -> d == dir || rules.isChatMedia(d) }
                .forEach { file ->
                    if (isCancelled()) return ChatMediaReport(files.sortedByDescending { it.size }, clock())
                    if (!file.isFile || file.name.startsWith(".") || !rules.isChatMedia(file)) return@forEach
                    val inside = file.relativeTo(dir).invariantSeparatorsPath.split('/')
                    files += ChatMediaFile(
                        path = file.unixPath,
                        name = file.name,
                        size = file.length(),
                        lastModified = file.lastModified(),
                        app = root.app,
                        type = typeOf(root.app, inside.first(), file.name),
                        sent = inside.dropLast(1).any { it.equals(SENT_FOLDER, ignoreCase = true) },
                    )
                }
        }
        return ChatMediaReport(files.sortedByDescending { it.size }, clock())
    }

    companion object {
        private const val SENT_FOLDER = "Sent"

        private val byFolder = mapOf(
            "video" to ChatMediaType.VIDEOS,
            "video notes" to ChatMediaType.VIDEOS,
            "images" to ChatMediaType.IMAGES,
            "voice notes" to ChatMediaType.VOICE_NOTES,
            "audio" to ChatMediaType.AUDIO,
            "documents" to ChatMediaType.DOCUMENTS,
            "animated gifs" to ChatMediaType.GIFS,
            "stickers" to ChatMediaType.STICKERS,
        )

        /**
         * Type from the app's folder name (`WhatsApp Voice Notes`, `Telegram Video`…),
         * falling back to the file extension for folders the app adds later.
         */
        fun typeOf(app: ChatApp, folder: String, fileName: String): ChatMediaType {
            if (folder.equals(ChatMediaLocations.STATUSES_FOLDER, ignoreCase = true)) return ChatMediaType.STATUSES
            if (folder.startsWith(app.folderPrefix, ignoreCase = true)) {
                byFolder[folder.substring(app.folderPrefix.length).lowercase()]?.let { return it }
            }
            return when (FileCategory.fromFileName(fileName)) {
                FileCategory.VIDEOS -> ChatMediaType.VIDEOS
                FileCategory.PICTURES -> ChatMediaType.IMAGES
                FileCategory.AUDIO -> ChatMediaType.AUDIO
                FileCategory.DOCUMENTS -> ChatMediaType.DOCUMENTS
                else -> ChatMediaType.OTHER
            }
        }
    }
}

package app.declutter.data.chat

import app.declutter.data.storage.SafetyRules
import app.declutter.domain.model.ChatApp
import app.declutter.domain.model.ChatMediaType
import app.declutter.writeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatMediaScannerTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var scanner: ChatMediaScanner

    @Before
    fun setUp() {
        root = tmp.newFolder("storage")
        scanner = ChatMediaScanner(root, SafetyRules(root, File(root, ".DeclutterTrash")))
        val wa = "Android/media/com.whatsapp/WhatsApp/Media"
        root.writeFile("$wa/WhatsApp Video/VID-1.mp4", 5000)
        root.writeFile("$wa/WhatsApp Video/Sent/VID-2.mp4", 4000)
        root.writeFile("$wa/WhatsApp Images/IMG-1.jpg", 3000)
        root.writeFile("$wa/WhatsApp Images/.nomedia", 0)
        root.writeFile("$wa/WhatsApp Voice Notes/202651/PTT-1.opus", 2000)
        root.writeFile("$wa/.Statuses/status.mp4", 1500)
        root.writeFile("$wa/WhatsApp Images/.hidden-cache/x.jpg", 999)
        root.writeFile("Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db", 9000)
        root.writeFile("Telegram/Telegram Documents/report.pdf", 1000)
        root.writeFile("Download/not-chat.mp4", 8000)
    }

    @Test
    fun `finds media from every chat app, biggest first`() {
        val report = scanner.scan()
        assertEquals(
            listOf("VID-1.mp4", "VID-2.mp4", "IMG-1.jpg", "PTT-1.opus", "status.mp4", "report.pdf"),
            report.files.map { it.name },
        )
        assertEquals(16_500L, report.totalSize)
        assertEquals(listOf(ChatApp.WHATSAPP, ChatApp.TELEGRAM), report.apps)
    }

    @Test
    fun `classifies by folder and marks sent copies`() {
        val byName = scanner.scan().files.associateBy { it.name }
        assertEquals(ChatMediaType.VIDEOS, byName.getValue("VID-1.mp4").type)
        assertFalse(byName.getValue("VID-1.mp4").sent)
        assertTrue(byName.getValue("VID-2.mp4").sent)
        assertEquals(ChatMediaType.VOICE_NOTES, byName.getValue("PTT-1.opus").type)
        assertEquals(ChatMediaType.STATUSES, byName.getValue("status.mp4").type)
        assertEquals(ChatMediaType.DOCUMENTS, byName.getValue("report.pdf").type)
        assertEquals(ChatApp.TELEGRAM, byName.getValue("report.pdf").app)
    }

    @Test
    fun `type falls back to the file extension for unknown folders`() {
        assertEquals(ChatMediaType.VIDEOS, ChatMediaScanner.typeOf(ChatApp.TELEGRAM, "Telegram Stories", "clip.mp4"))
        assertEquals(ChatMediaType.GIFS, ChatMediaScanner.typeOf(ChatApp.WHATSAPP_BUSINESS, "WhatsApp Business Animated Gifs", "a.mp4"))
        assertEquals(ChatMediaType.OTHER, ChatMediaScanner.typeOf(ChatApp.WHATSAPP, "Something", "data.bin"))
    }
}

package app.declutter.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FileCategoryTest {

    @Test
    fun `known extensions map to their category, ignoring case`() {
        assertEquals(FileCategory.VIDEOS, FileCategory.fromFileName("Trip.MP4"))
        assertEquals(FileCategory.PICTURES, FileCategory.fromFileName("IMG_001.jpg"))
        assertEquals(FileCategory.AUDIO, FileCategory.fromFileName("song.mp3"))
        assertEquals(FileCategory.DOCUMENTS, FileCategory.fromFileName("report.pdf"))
        assertEquals(FileCategory.ARCHIVES, FileCategory.fromFileName("backup.zip"))
        assertEquals(FileCategory.APKS, FileCategory.fromFileName("app-release.apk"))
    }

    @Test
    fun `unknown or missing extensions are OTHER`() {
        assertEquals(FileCategory.OTHER, FileCategory.fromFileName("data.xyz"))
        assertEquals(FileCategory.OTHER, FileCategory.fromFileName("README"))
        assertEquals(FileCategory.OTHER, FileCategory.fromFileName(""))
    }
}

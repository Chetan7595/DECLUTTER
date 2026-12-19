package app.declutter.data.link

import android.content.Context
import android.provider.MediaStore
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class MediaItem(
    /** Only meaningful for this connection: the PC can only ask for items it was given. */
    val id: String,
    val name: String,
    val folder: String,
    val size: Long,
    /** Seconds since 1970. */
    val modified: Long,
    /** "video" or "photo". */
    val kind: String,
)

/** The biggest photos and videos on the phone, straight from Android's media index. */
class PhoneMedia(private val context: Context) {

    fun biggest(limit: Int = 500, minBytes: Long = 1024 * 1024): List<Pair<MediaItem, String>> {
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            @Suppress("DEPRECATION") MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
        )
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?) AND ${MediaStore.Files.FileColumns.SIZE} >= ?"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
            minBytes.toString(),
        )
        val out = ArrayList<Pair<MediaItem, String>>()
        context.contentResolver.query(uri, projection, selection, args, "${MediaStore.Files.FileColumns.SIZE} DESC")?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val path = c.getString(1) ?: continue
                val file = File(path)
                if (!file.isFile) continue
                val kind = if (c.getInt(4) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) "video" else "photo"
                val item = MediaItem(
                    id = "${kind[0]}${c.getLong(0)}",
                    name = file.name,
                    folder = file.parent.orEmpty(),
                    size = file.length(),
                    modified = c.getLong(3),
                    kind = kind,
                )
                out += item to path
            }
        }
        return out
    }
}

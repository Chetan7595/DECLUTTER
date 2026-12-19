package app.declutter.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.declutter.domain.model.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Small preview of an image or video file; an icon for anything else or while loading. */
@Composable
fun Thumbnail(path: String, modifier: Modifier = Modifier) {
    val category = FileCategory.fromFileName(path)
    val bitmap by produceState<Bitmap?>(initialValue = ThumbnailCache.get(path), path) {
        if (value == null && (category == FileCategory.PICTURES || category == FileCategory.VIDEOS)) {
            value = withContext(Dispatchers.IO) { ThumbnailCache.load(path, category) }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            Icon(
                when (category) {
                    FileCategory.PICTURES -> Icons.Outlined.Image
                    FileCategory.VIDEOS -> Icons.Outlined.Movie
                    else -> Icons.Outlined.Description
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** Memory cache of decoded thumbnails, sized to an eighth of the app's memory. */
internal object ThumbnailCache {
    private const val TARGET = 240

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun get(path: String): Bitmap? = cache.get(path)

    fun load(path: String, category: FileCategory): Bitmap? {
        val bitmap = try {
            if (category == FileCategory.VIDEOS) video(path) else image(path)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
        bitmap?.let { cache.put(path, it) }
        return bitmap
    }

    private fun image(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= TARGET) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun video(path: String): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ThumbnailUtils.createVideoThumbnail(File(path), Size(TARGET, TARGET), null)
        } else {
            MediaMetadataRetriever().run {
                try {
                    setDataSource(path)
                    getFrameAtTime(0)
                } finally {
                    release()
                }
            }
        }
}

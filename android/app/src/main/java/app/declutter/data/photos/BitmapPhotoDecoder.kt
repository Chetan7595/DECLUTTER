package app.declutter.data.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** [PhotoDecoder] backed by [BitmapFactory]; decodes at a reduced size to stay fast and small. */
class BitmapPhotoDecoder(private val targetSize: Int = PhotoAnalyzer.ANALYSIS_SIZE) : PhotoDecoder {

    override fun decode(file: File): DecodedPhoto? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null

        var sample = 1
        while (max(width, height) / (sample * 2) >= targetSize) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = try {
            BitmapFactory.decodeFile(file.path, options)
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null

        val scale = targetSize.toFloat() / max(decoded.width, decoded.height)
        val bitmap = if (scale < 1f) {
            decoded.scale(
                max(1, (decoded.width * scale).roundToInt()),
                max(1, (decoded.height * scale).roundToInt()),
            ).also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        val argb = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val gray = IntArray(argb.size) { i ->
            val c = argb[i]
            ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        }
        val image = GrayImage(bitmap.width, bitmap.height, gray)
        bitmap.recycle()
        return DecodedPhoto(image, width, height)
    }
}

package glass.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import java.io.ByteArrayOutputStream

/**
 * Kareyi yalnızca bellekte en fazla 1280x720 JPEG'e çevirir (SPEC 2: üçüncü taraf kamera <= 720p).
 * Diske hiçbir şey yazmaz; ara Bitmap'ler iş bitince `recycle` edilir.
 */
object FrameCodec {
    const val MAX_LONG = 1280
    const val MAX_SHORT = 720
    private const val QUALITY = 85

    fun toJpeg720(input: ByteArray, rotationDegrees: Int = 0): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(input, 0, input.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_LONG &&
            minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SHORT
        ) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(input, 0, input.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null

        val long = maxOf(decoded.width, decoded.height)
        val short = minOf(decoded.width, decoded.height)
        val scale = minOf(1f, MAX_LONG.toFloat() / long, MAX_SHORT.toFloat() / short)
        val matrix = Matrix().apply {
            postScale(scale, scale)
            if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
        }
        val out = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (out !== decoded) decoded.recycle()
        return try {
            ByteArrayOutputStream().use { bos ->
                out.compress(Bitmap.CompressFormat.JPEG, QUALITY, bos)
                bos.toByteArray()
            }
        } finally {
            out.recycle()
        }
    }
}

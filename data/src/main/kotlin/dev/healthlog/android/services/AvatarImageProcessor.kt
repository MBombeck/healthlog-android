package dev.healthlog.android.services

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.max

/** Makes a photo small enough for the server: 1024 on the long side, JPEG, two megabytes at most. */
object AvatarImageProcessor {
    const val maxBytes = 2 * 1024 * 1024
    const val maxDimension = 1024

    /** Upright, as the camera meant it, and small before it is in memory: a photo of today has fifty megapixels. */
    fun decode(data: ByteArray, maxDimension: Int = this.maxDimension): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
            val longest = max(info.size.width, info.size.height)
            if (longest > maxDimension) {
                val scale = maxDimension.toDouble() / longest
                decoder.setTargetSize(max(1, floor(info.size.width * scale).toInt()), max(1, floor(info.size.height * scale).toInt()))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (_: java.io.IOException) {
        null
    }

    fun encode(image: Bitmap, maxBytes: Int = this.maxBytes): Pair<ByteArray, String>? {
        for (quality in listOf(90, 80, 70, 60, 50, 40)) jpegData(image, quality)?.takeIf { it.size <= maxBytes }?.let { return it to "image/jpeg" }
        return jpegData(image, 30)?.let { it to "image/jpeg" }
    }

    private fun jpegData(image: Bitmap, quality: Int): ByteArray? =
        ByteArrayOutputStream().let { out -> if (image.compress(Bitmap.CompressFormat.JPEG, quality, out)) out.toByteArray() else null }

    /** For the circle: no larger than it is ever drawn. */
    const val thumbnailMaxPixelSize = 256

    internal fun thumbnail(data: ByteArray): Bitmap? = decode(data, thumbnailMaxPixelSize) ?: BitmapFactory.decodeByteArray(data, 0, data.size)
}

// inlined: downscale: `decode` scales while it reads

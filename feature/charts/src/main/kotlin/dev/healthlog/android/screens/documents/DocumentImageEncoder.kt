package dev.healthlog.android.screens.documents

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import dev.healthlog.android.models.of
import dev.healthlog.android.screens.labs.LabScanPDF
import dev.healthlog.android.screens.labs.LabScanPage
import dev.healthlog.android.util.rounded
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * Pictures for the vault, made smaller on the phone before they go out. A photo
 * becomes a JPEG every browser shows; the pages of a scan become one PDF.
 */
object DocumentImageEncoder {
    /** Pixels of the longer edge, as on the web: 1 to 3 MB a page and far inside what the server reads. */
    const val maxEdge = 3_000

    /** Upright, whatever the camera noted about its turn. Null when it is no picture. */
    suspend fun page(source: ImageDecoder.Source): LabScanPage? = withContext(Dispatchers.IO) {
        try {
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val target = targetPixelSize(info.size)
                if (target != info.size) decoder.setTargetSize(target.width, target.height)
            }
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            LabScanPage(bytes.toByteString(), bitmap.width, bitmap.height)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    suspend fun jpeg(from: ByteString): ByteString? = page(ImageDecoder.createSource(ByteBuffer.wrap(from.toByteArray())))?.jpeg

    /** One page for each picture. */
    fun pdf(pages: List<LabScanPage>): ByteString? = if (pages.isEmpty()) null else LabScanPDF.of(pages)

    /** Never larger than it was. */
    fun targetPixelSize(of: android.util.Size): android.util.Size {
        val longest = maxOf(of.width, of.height)
        if (longest <= maxEdge) return of
        val factor = maxEdge.toDouble() / longest
        return android.util.Size((of.width * factor).rounded().toInt(), (of.height * factor).rounded().toInt())
    }
}

// inlined: encodeJPEG, encodePDF, downscaled: page, which decodes at the wanted size, and LabScanPDF

package dev.healthlog.android.screens.documents

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import dev.healthlog.android.screens.paper
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

/** The reader of the phone is native and missing in a test: every file has three pages of [paper], and one that is no PDF is refused. */
@Implements(PdfRenderer::class)
class PaperPdfRenderer {
    @Implementation
    fun __constructor__(handle: ParcelFileDescriptor) {
        val start = ParcelFileDescriptor.AutoCloseInputStream(handle).use { it.readNBytes(4) }
        if (String(start) != "%PDF") throw java.io.IOException("no PDF")
    }

    @Implementation
    fun getPageCount(): Int = 3

    @Implementation
    fun openPage(index: Int): PdfRenderer.Page = Shadow.newInstanceOf(PdfRenderer.Page::class.java)

    @Implementation
    fun close() = Unit

    @Implements(PdfRenderer.Page::class)
    class Page {
        @Implementation
        fun getWidth(): Int = 595

        @Implementation
        fun getHeight(): Int = 842

        @Implementation
        fun render(destination: Bitmap, clip: Rect?, transform: Matrix?, mode: Int) =
            Canvas(destination).drawBitmap(paper(), null, Rect(0, 0, destination.width, destination.height), null)

        @Implementation
        fun close() = Unit
    }
}

package dev.healthlog.android.screens.documents

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import dev.healthlog.android.screens.jpeg
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** From `DocumentFilingDayTests.swift` and `DocumentImageEncoderTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentPageRulesTests {
    @Test
    fun `the filing day has no zone, and only a pick by the person writes`() {
        assertEquals(ZoneOffset.UTC, DocumentDetailScreen.filingPickerZone)
        assertEquals("2026-11-24", DocumentDetailScreen.parseDay("2026-11-24").toString())
        assertEquals("2026-11-24", DocumentDetailScreen.parseDay("2026-11-24T23:30:00.000Z").toString())
        assertNull(DocumentDetailScreen.parseDay("soon"))
        assertFalse("a document without a day shows today and does not write it", DocumentDetailScreen.shouldCommitDay("2026-11-24", stored = null, synced = "2026-11-24"))
        assertTrue(DocumentDetailScreen.shouldCommitDay("2026-11-20", stored = null, synced = "2026-11-24"))
        assertFalse(DocumentDetailScreen.shouldCommitDay("2026-11-20", stored = "2026-11-20", synced = "2026-11-24"))
    }

    private fun photo(width: Int, height: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }.jpeg().toByteString()
    private fun size(of: ByteArray) = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(of, 0, of.size, it) }.let { it.outWidth to it.outHeight }

    @Test
    fun `a large photo is made smaller, a small one is left at its size`() = runBlocking {
        assertEquals(3000 to 2250, size(checkNotNull(DocumentImageEncoder.jpeg(photo(4032, 3024))).toByteArray()))
        assertEquals(1200 to 900, size(checkNotNull(DocumentImageEncoder.jpeg(photo(1200, 900))).toByteArray()))
        assertNull("what is no picture is none", DocumentImageEncoder.jpeg("%PDF".toByteArray().toByteString()))
    }

    @Test
    fun `the pages of a scan become one file`() = runBlocking {
        assertNull(DocumentImageEncoder.pdf(emptyList()))
        val page = checkNotNull(DocumentImageEncoder.page(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(photo(1200, 900).toByteArray()))))
        val pdf = checkNotNull(DocumentImageEncoder.pdf(listOf(page, page))).utf8()
        assertTrue(pdf.startsWith("%PDF"))
        assertEquals(2, Regex("/Type */Page\\b").findAll(pdf).count())
    }
}

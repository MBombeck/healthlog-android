package dev.healthlog.android.stores

import android.graphics.Bitmap
import android.graphics.Color
import dev.healthlog.android.Answer
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.util.decodeJSON
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

/** From `DocumentThumbnailTests.swift`: asked for only where the server holds one, kept in memory, never past a sign-out. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentThumbnailTests : StoreTest() {
    private fun document(flag: String = "") = decodeJSON<InboundDocument>(
        """{"id":"d1","kind":"OTHER","mimeType":"application/pdf","status":"STORED","servingClass":"inline"$flag}""".encodeToByteArray(),
    )

    private val withPicture = document(""","hasThumbnail":true""")
    private val store by lazy { DocumentsStore(DocumentsRepository(api = world.api)) }
    private val png = ByteArrayOutputStream().also {
        Bitmap.createBitmap(452, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }.compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Test
    fun `the list says whether a picture exists, and an older server means no`() {
        assertTrue(withPicture.hasThumbnail)
        assertFalse(document().hasThumbnail)
    }

    @Test
    fun `without a picture nothing is asked, and one that fails is asked for again`() = onMain {
        assertNull(store.thumbnail(`for` = document()))
        assertTrue(server.asked.isEmpty())
        server.answer = { Answer(500) }
        assertNull(store.thumbnail(`for` = withPicture))
        assertNull(store.thumbnail(`for` = withPicture))
        assertEquals("once each, not four times", List(2) { "GET /api/documents/inbound/d1/thumbnail" }, server.asked)
        assertEquals("image/jpeg", server.requests.first().headers["Accept"])
    }

    @Test
    fun `it is asked for once and gone with the sign-out`() = onMain {
        server.picture = png
        val first = checkNotNull(store.thumbnail(`for` = withPicture))
        assertTrue(maxOf(first.width, first.height) <= DocumentThumbnails.maxPixelSize)
        assertSame(first, store.thumbnail(`for` = withPicture))
        assertEquals(1, server.asked.size)
        store.clearOnLogout()
        assertNull(store.thumbnails.image(id = "d1"))
    }

    @Test
    fun `one that arrives after the sign-out is dropped`() = onMain {
        server.picture = png
        server.answer = { Thread.sleep(300); Answer(200) }
        val load = async { store.thumbnail(`for` = withPicture) }
        while (server.asked.isEmpty()) delay(5)
        store.clearOnLogout()
        assertNull(load.await())
        assertNull(store.thumbnails.image(id = "d1"))
    }

    @Test
    fun `one of another epoch is not kept, whatever the session says`() {
        val thumbnails = DocumentThumbnails()
        val before = thumbnails.epoch
        val image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        thumbnails.wipe()
        assertFalse(thumbnails.keep(image, id = "d1", epoch = before))
        assertTrue(thumbnails.keep(image, id = "d1", epoch = thumbnails.epoch))
    }
}

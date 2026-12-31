package dev.healthlog.android.screens.documents

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.screens.DOCUMENTS
import dev.healthlog.android.screens.RecordsWorld
import dev.healthlog.android.screens.jpeg
import dev.healthlog.android.screens.paper
import dev.healthlog.android.screens.withVault
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.util.localized
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What comes in from the camera, the picker and other apps: it is only stored for the person and the record it was taken for, and only after a yes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentIntakeTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val world = RecordsWorld().withVault()
    private val phone = Phone()
    private val intake = DocumentIntake(world.container, context).apply { phone = this@DocumentIntakeTests.phone }
    private val stored = """{"id":"new","kind":"OTHER","filename":"x.pdf","mimeType":"application/pdf","byteSize":8,"status":"STORED","createdAt":"2026-11-30T09:00:00Z","updatedAt":"2026-11-30T09:00:00Z"}"""

    private class Phone : DocumentIntakePhone {
        override var hasCamera = true
        var photo: ByteArray? = paper().jpeg()
        var target: String? = null
        override fun pickFiles(types: List<String>) = Unit
        override fun pickPhotos(max: Int) = Unit
        override fun takePhoto(into: File): Boolean {
            into.writeBytes(photo ?: return false)
            return true
        }

        override fun chooseTarget(filename: String, mimeType: String) {
            target = "$filename $mimeType"
        }
    }

    @After
    fun close() = world.close()

    private fun until(what: String, met: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!met()) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.nanoTime() < end) { "never: $what" }
            Thread.sleep(5)
        }
    }

    private fun uploads() = synchronized(world.writes) { world.writes.filter { it.startsWith("POST $DOCUMENTS ") } }
    private fun idle() = until("the upload ends") { !intake.isUploading }
    private fun accepts() = world.instead.set("POST $DOCUMENTS", 200 to stored)

    private fun page() {
        val before = intake.pages.size
        intake.takePhoto()
        intake.photoArrived(true)
        until("a page") { intake.pages.size == before + 1 }
    }

    @Test
    fun `the pages of a scan wait for a yes and go out as one PDF for the episode they were taken for`() {
        accepts()
        intake.opened(DocumentIntake.Target("c1"))
        page()
        page()
        assertTrue(intake.wantsSheet)
        assertEquals(emptyList<String>(), uploads())
        intake.uploadWaiting()
        assertTrue(intake.isUploading)
        intake.uploadWaiting()
        idle()
        val sent = uploads().single()
        assertTrue(sent.take(4000), "scan.pdf" in sent && "%PDF" in sent && "c1" in sent)
        assertEquals(1, intake.completed)
        assertFalse(intake.wantsSheet)
    }

    @Test
    fun `a refused file stays for another try and says why`() {
        world.instead["POST $DOCUMENTS"] = 503 to "{}"
        intake.opened(DocumentIntake.Target())
        page()
        intake.uploadWaiting()
        idle()
        assertNotNull(intake.error)
        assertEquals(listOf("scan.pdf"), intake.refused.map { it.filename })
        assertEquals(0, intake.completed)
        accepts()
        intake.retry()
        idle()
        assertNull(intake.error)
        assertEquals(1, intake.completed)
        assertEquals(2, uploads().size)
    }

    @Test
    fun `what one person took is gone when another one opens the sheet, and is never stored for them`() {
        accepts()
        intake.opened(DocumentIntake.Target())
        page()
        intake.sharedArrived(sharedFiles(context, "Arztbrief.pdf"))
        runBlocking { world.container.authStore.logout() }
        intake.uploadWaiting()
        assertFalse(intake.isUploading)
        intake.opened(DocumentIntake.Target())
        assertFalse(intake.wantsSheet)
        assertEquals(emptyList<String>(), uploads())
    }

    @Test
    fun `a file shared before anybody signed in goes to whoever says yes to it`() {
        accepts()
        runBlocking { world.container.authStore.logout() }
        intake.sharedArrived(sharedFiles(context, "Arztbrief.pdf"))
        intake.uploadWaiting()
        assertEquals("nobody is signed in", emptyList<String>(), uploads())
        assertEquals(1, intake.shared.size)
    }

    @Test
    fun `another app hands over what it owns, never a path or a file of this app`() {
        intake.sharedArrived(listOf(Uri.parse("file:///data/data/${context.packageName}/databases/x"), Uri.parse("content://${context.packageName}.files/x.pdf"), Uri.parse("https://example.org/x.pdf")))
        assertFalse(intake.wantsSheet)
        assertFalse(intake.takeArrival())
        intake.sharedArrived(sharedFiles(context, "a.pdf", "b.pdf"))
        assertTrue(intake.takeArrival())
        assertFalse("each share leads to the vault once", intake.takeArrival())
        intake.removeShared(0)
        assertEquals(1, intake.shared.size)
        intake.closed()
        assertFalse(intake.wantsSheet)
    }

    @Test
    fun `a photo not taken is no page, and no camera says so`() {
        intake.opened(DocumentIntake.Target())
        intake.takePhoto()
        intake.photoArrived(false)
        assertEquals(0, intake.pages.size)
        phone.photo = null
        intake.takePhoto()
        assertNotNull(intake.error)
        page0()
    }

    private fun page0() {
        phone.photo = "no picture".toByteArray()
        intake.takePhoto()
        assertNull(intake.error)
        intake.photoArrived(true)
        until("the sentence") { intake.error != null }
        assertEquals(0, intake.pages.size)
    }

    @Test
    fun `an unreadable file is counted and the others are stored`() {
        accepts()
        intake.opened(DocumentIntake.Target())
        val broken = Uri.parse("content://other.app/gone.pdf")
        shadowOf(context.contentResolver).registerInputStreamSupplier(broken) { throw java.io.IOException("gone") }
        intake.filesArrived(sharedFiles(context, "a.pdf") + broken)
        idle()
        assertEquals(1, uploads().size)
        assertNotNull(intake.error)
        assertEquals(0, intake.completed)
    }

    /** Read whole, it took the memory of the app before anybody looked at its size. */
    @Test
    fun `a file larger than the server takes says so, and the others are stored`() {
        accepts()
        runBlocking { world.container.documentsStore.load() }
        intake.opened(DocumentIntake.Target())
        val film = Uri.parse("content://other.app/film.pdf")
        var read = 0L
        shadowOf(context.contentResolver).registerInputStreamSupplier(film) {
            object : InputStream() {
                override fun read(): Int = 0.also { read += 1 }
                override fun read(into: ByteArray, off: Int, len: Int): Int = len.also { read += it }
            }
        }
        intake.filesArrived(sharedFiles(context, "a.pdf") + film)
        idle()
        assertEquals(1, uploads().size)
        val limit = world.container.documentsStore.usage!!.maxFileBytes
        assertTrue("$read bytes for a limit of $limit", read < limit + 1_000_000)
        assertEquals(localized("documents.upload.partial", 1, 2), intake.error)
        assertEquals("another try would not make it smaller", 0, intake.refused.size)
        intake.filesArrived(listOf(film))
        idle()
        assertEquals("alone it says why", localized("documents.error.fileTooLarge", DocumentFormat.bytes(limit)), intake.error)
    }

    @Test
    fun `the original is written where the person chose, and nothing without a choice`() {
        val document = runBlocking {
            world.container.documentsStore.load()
            world.container.documentsStore.documents.first { it.id == "d1" }
        }
        val out = ByteArrayOutputStream()
        val uri = Uri.parse("content://folder.app/1")
        shadowOf(context.contentResolver).registerOutputStream(uri, out)
        var failed = 0
        intake.save(document) { failed += 1 }
        assertTrue(phone.target.orEmpty().endsWith("image/jpeg"))
        intake.targetArrived(null)
        intake.targetArrived(uri)
        assertEquals("the choice was called off", 0, out.size())
        intake.save(document) { failed += 1 }
        intake.targetArrived(uri)
        until("the file") { out.size() > 0 }
        assertEquals(paper().jpeg().size, out.size())
        world.files.clear()
        world.instead["$DOCUMENTS/d1/original"] = 503 to "{}"
        intake.save(document) { failed += 1 }
        intake.targetArrived(uri)
        until("the failure") { failed == 1 }
    }

    @Test
    fun `the picker of the system is never opened for everything`() {
        assertEquals(listOf("application/pdf", "image/jpeg"), DocumentIntake.acceptedTypes(listOf(".pdf", ".jpg", ".jpeg", ".unknown-kind")))
        assertTrue(DocumentIntake.acceptedTypes(listOf(".unknown-kind")).none { it == "*/*" })
    }
}

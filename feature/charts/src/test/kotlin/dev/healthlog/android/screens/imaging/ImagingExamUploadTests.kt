package dev.healthlog.android.screens.imaging

import androidx.compose.runtime.snapshots.Snapshot
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingPermissions
import dev.healthlog.android.screens.RecordsWorld
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.util.concurrent.CountDownLatch
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** What the form puts into the vault, what it says about it, and what it leaves there. */
class ImagingExamUploadTests : ScreensTest() {
    private val world = RecordsWorld()
    private val state by lazy { ImagingExamState(world.container, null, ImagingPermissions.owner) }

    @After
    fun close() = world.close()

    private fun file(name: String, isReadable: Boolean = true) = PickedFile(name, "application/pdf") { if (isReadable) name.encodeUtf8() else null }

    private fun writes(method: String) = synchronized(world.writes) { world.writes.filter { it.startsWith("$method documents/inbound") } }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue("never: $what", System.nanoTime() < end)
            Snapshot.sendApplyNotifications()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Runs [work] on the main thread to its end. */
    private fun run(work: suspend () -> Unit) {
        var isDone = false
        Task {
            work()
            isDone = true
        }
        waitUntil("the end of the work") { isDone }
    }

    /** Long enough for a write that should not come. */
    private fun settle() {
        val end = System.nanoTime() + 300_000_000
        waitUntil("the pause") { System.nanoTime() > end }
    }

    @Test
    fun `a file that lands after the form is gone goes to the trash`() {
        val held = CountDownLatch(1)
        world.heldUpload = held
        Task { state.upload(listOf(file("a.pdf"))) }
        waitUntil("the upload") { writes("POST").isNotEmpty() }
        state.leave()
        settle()
        assertEquals("nothing to throw away yet", emptyList<String>(), writes("DELETE"))
        held.countDown()
        waitUntil("the deletion") { writes("DELETE").isNotEmpty() }
        assertEquals(1, writes("DELETE").size)
        assertTrue(writes("DELETE").single(), "up1" in writes("DELETE").single())
    }

    @Test
    fun `what a saved exam keeps stays, whatever closes the form afterwards`() {
        run { state.upload(listOf(file("a.pdf"))) }
        assertEquals(listOf("up1"), state.draft.documentIds)
        state.draft = state.draft.copy(modality = ImagingModality.Mri)
        run { assertTrue(state.save()) }
        state.leave()
        settle()
        assertEquals(emptyList<String>(), writes("DELETE"))
    }

    @Test
    fun `files nobody can read are all counted`() {
        run { state.upload(listOf(file("a", false), file("b", false), file("c", false))) }
        assertEquals(localized("documents.upload.unreadable", 3), state.uploadError)
        assertEquals(emptyList<String>(), writes("POST"))
        assertTrue(state.refused.isEmpty())
    }

    @Test
    fun `a mixed result says how many of how many, and another try sends the refused ones alone`() {
        world.uploads += listOf(201, 429, 429)
        run { state.upload(listOf(file("a.pdf"), file("b.pdf"), file("c.pdf"), file("d", false))) }
        assertEquals(localized("documents.upload.partial", 1, 4), state.uploadError)
        assertEquals(listOf("b.pdf", "c.pdf"), state.refused.map { it.filename })
        run { state.retry() }
        assertNull(state.uploadError)
        assertTrue(state.refused.isEmpty())
        val sent = writes("POST").drop(3)
        assertEquals(listOf(true, true), listOf("b.pdf", "c.pdf").mapIndexed { index, name -> name in sent[index] })
        assertEquals(2, sent.size)
    }

    @Test
    fun `one reason speaks for itself`() {
        world.uploads += listOf(429)
        run { state.upload(listOf(file("a.pdf"))) }
        assertEquals(localized("documents.error.rateLimited"), state.uploadError)
    }
}

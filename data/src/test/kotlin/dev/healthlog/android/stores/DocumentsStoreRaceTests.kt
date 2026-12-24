package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.models.documents.DocumentImportOutcome
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An answer that comes late must not overwrite a newer one. The server of the
 * test holds one back until the store has gone on, and then lets it go.
 */
class DocumentsStoreRaceTests : StoreTest() {
    /** Holds one answer until the test has seen what it must not destroy. */
    private class Gate {
        private val reached = CountDownLatch(1)
        private val released = CountDownLatch(1)

        fun hold() {
            reached.countDown()
            released.await(20, TimeUnit.SECONDS)
        }

        suspend fun awaitHeld() = withContext(Dispatchers.IO) { assertTrue(reached.await(20, TimeUnit.SECONDS)) }

        fun release() = released.countDown()
    }

    private val alpha = usage(bytes = 10, episode = "Alpha")
    private val beta = usage(bytes = 99, episode = "Beta")
    private val switchedOff = Answer(
        403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"${ModuleKey.inboundDocuments.wireKey}"}}""",
    )
    private var usageCalls = 0

    private fun usage(bytes: Int, episode: String) = Answer.data(
        """
        {"usedBytes":$bytes,"quotaBytes":1000,"maxFileBytes":500,"acceptedExtensions":[".pdf"],
         "linkedEpisodes":[{"episodeId":"e-$episode","name":"$episode"}]}
        """,
    )

    private fun page(vararg ids: String, next: String? = null): Answer {
        val rows = ids.joinToString(",") { """{"id":"$it","kind":"OTHER","title":"$it","mimeType":"application/pdf","byteSize":1,"status":"STORED"}""" }
        return Answer.data("""{"documents":[$rows],"nextCursor":${next?.let { "\"$it\"" }}}""")
    }

    private fun store() = DocumentsStore(DocumentsRepository(world.api))

    /** Each store of a test counts its own questions. */
    private fun answers(usage: (Int) -> Answer = { alpha }, other: (RecordedRequest) -> Answer) {
        usageCalls = 0
        server.answer = { request ->
            if (request.url.encodedPath == "/api/documents/inbound/usage") {
                usage(synchronized(this) { usageCalls += 1; usageCalls })
            } else {
                other(request)
            }
        }
    }

    /** "d-b" for the question b, else "d-a". */
    private fun byQuestion(request: RecordedRequest) = page(if (request.url.queryParameter("q") == "b") "d-b" else "d-a")

    private suspend fun CoroutineScope.whileHeld(gate: Gate, pending: suspend () -> Unit, meanwhile: suspend () -> Unit) {
        val job = launch { pending() }
        gate.awaitHeld()
        meanwhile()
        gate.release()
        job.join()
    }

    @Test
    fun `how full the vault is, asked for under the last filter, comes too late`() = onMain {
        val gate = Gate()
        val store = store()
        answers(
            usage = { call ->
                if (call == 2) gate.hold()
                if (call >= 3) beta else alpha
            },
            other = ::byQuestion,
        )
        store.applyFilter(DocumentListFilter(q = "a"))
        assertEquals(10L, store.usage?.usedBytes)
        whileHeld(gate, pending = { store.refreshUsage() }) {
            store.applyFilter(DocumentListFilter(q = "b"))
            assertEquals(listOf("d-b"), store.documents.map { it.id })
        }
        assertEquals(99L, store.usage?.usedBytes)
        assertEquals(listOf("Beta"), store.conditionChips.map { it.name })
        assertFalse(store.isLoading || store.isLoadingMore)
        assertEquals(listOf("d-b"), store.documents.map { it.id })
    }

    @Test
    fun `a page that comes after a reload leaves no spinner, and the next one can be asked for`() = onMain {
        val gate = Gate()
        val store = store()
        answers { request ->
            val cursor = request.url.queryParameter("cursor")
            if (cursor == null) {
                page("d1", next = "page-2")
            } else {
                gate.hold()
                page("d2-$cursor")
            }
        }
        store.load()
        whileHeld(gate, pending = { store.loadMore() }) { store.load() }
        assertFalse(store.isLoadingMore)
        store.loadMore()
        assertEquals(listOf("d1", "d2-page-2"), store.documents.map { it.id })
    }

    @Test
    fun `a delete that fails does not come back into another list`() = onMain {
        val gate = Gate()
        val store = store()
        answers { request ->
            if (request.method != "DELETE") return@answers byQuestion(request)
            gate.hold()
            Answer.refusal(422, "boom")
        }
        store.applyFilter(DocumentListFilter(q = "a"))
        whileHeld(gate, pending = { store.delete(store.documents.single(), undoMessage = "undo") }) { store.applyFilter(DocumentListFilter(q = "b")) }
        assertEquals(listOf("d-b"), store.documents.map { it.id })
        assertNull(store.lastError)
    }

    @Test
    fun `after the sign-out nothing under way shows anything`() = onMain {
        // Also when the session itself is ended first, as the container does it.
        for (endsSession in listOf(false, true)) {
            for (method in listOf("GET", "DELETE")) {
                val gate = Gate()
                val registry = AuthenticatedSessionLeaseRegistry().apply { activate(ownerID = "owner-a") }
                val store = store().apply { bindAuthenticatedSessionRegistry(registry) { "owner-a" } }
                answers(
                    usage = { call ->
                        if (call == 2 && method == "GET") gate.hold()
                        alpha
                    },
                ) { request ->
                    if (request.method != "DELETE") return@answers page("d-a")
                    gate.hold()
                    Answer.refusal(422, "boom")
                }
                store.load()
                assertNotNull(store.usage)
                whileHeld(gate, pending = { if (method == "GET") store.refreshUsage() else store.delete(store.documents.single(), undoMessage = "undo") }) {
                    if (endsSession) registry.invalidate()
                    store.clearOnLogout()
                }
                assertNull("$method $endsSession", store.usage)
                assertTrue("$method $endsSession", store.documents.isEmpty())
                assertNull("$method $endsSession", store.lastError)
            }
        }
    }

    @Test
    fun `an upload that is refused says so, and so does a file nobody could read`() = onMain {
        val store = store()
        answers { if (it.method == "POST") switchedOff else page() }
        store.load()
        val outcome = store.upload(DocumentUploadDraft("abc".encodeUtf8(), filename = "f.pdf", mimeType = "application/pdf"))
        assertEquals(DocumentOperationError.ModuleDisabled, outcome.failure)
        assertNotNull(store.lastUploadError)
        assertTrue(store.documents.isEmpty())

        val unreadable = DocumentImportOutcome(selected = 3, uploaded = 0, unreadable = 3, failures = emptyList())
        assertTrue(unreadable.failedCount == 3 && !unreadable.isComplete)
        val mixed = DocumentImportOutcome(selected = 2, uploaded = 1, unreadable = 0, failures = listOf(DocumentOperationError.NotAuthenticated))
        assertTrue(mixed.failedCount == 1 && !mixed.isComplete)
    }

    @Test
    fun `what the server refuses of several stays selected`() = onMain {
        val store = store()
        answers {
            if (it.method == "POST") {
                Answer.data("""{"results":[{"id":"d1","ok":true,"error":null},{"id":"d2","ok":false,"error":"notFound"}]}""")
            } else {
                page("d1", "d2")
            }
        }
        store.load()
        store.toggleSelection("d1")
        store.toggleSelection("d2")
        assertEquals(1, store.runBulk(DocumentBulkAction.setKind, kind = DocumentKind.labResult)?.failedCount)
        assertEquals(setOf("d2"), store.selection)
        assertNotNull(store.lastError)
        store.toggleSelection("d1")
        assertEquals(1, store.bulkDelete { "$it discarded" }?.okCount)
        assertEquals(setOf("d2"), store.selection)
    }

    @Test
    fun `an area that is switched off is said to the question of now only`() = onMain {
        val gate = Gate()
        val store = store()
        answers(
            usage = { call ->
                if (call == 2) {
                    gate.hold()
                    switchedOff
                } else {
                    alpha
                }
            },
            other = ::byQuestion,
        )
        store.applyFilter(DocumentListFilter(q = "a"))
        whileHeld(gate, pending = { store.refreshUsage() }) { store.applyFilter(DocumentListFilter(q = "b")) }
        assertFalse(store.isDisabled)
        assertEquals(listOf("d-b"), store.documents.map { it.id })

        answers(usage = { switchedOff }) { switchedOff }
        store.toggleSelection("d-b")
        store.applyFilter(DocumentListFilter(q = "still-here", year = 2026))
        assertTrue(store.isDisabled)
        assertTrue(store.documents.isEmpty() && store.selection.isEmpty())
        assertFalse("nothing is left to filter", store.filter.isActive)
    }
}

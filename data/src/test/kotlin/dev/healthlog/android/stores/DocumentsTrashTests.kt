package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.DocumentTrashRefusal
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.trashRefusal
import dev.healthlog.android.stores.DocumentsTrashStore.Phase
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was deleted last: the list with its cap, back into the vault, gone for good, and every way the server says no. */
class DocumentsTrashTests : StoreTest() {
    /** A small vault behind the server, so the next read sees every write. */
    private inner class Vault(@Volatile var live: List<String>, @Volatile var deleted: List<String>) {
        var truncated = false
        var brokenRow: String? = null
        var restoreRefusal: Answer? = null
        var listFailure: Answer? = null

        init {
            server.answer = { answer(it) }
        }

        val store = DocumentsStore(DocumentsRepository(world.api))
        val trash = DocumentsTrashStore(vault = store)

        private fun row(id: String) = """{"id":"$id","kind":"OTHER","title":"Doc $id","mimeType":"application/pdf","byteSize":1,"status":"STORED","facts":[]}"""

        private fun answer(request: RecordedRequest): Answer {
            val parts = request.url.encodedPath.removePrefix("/api/documents/inbound").trim('/')
            val id = parts.substringBefore('/')
            return when {
                parts == "usage" ->
                    Answer.data("""{"usedBytes":1,"quotaBytes":100,"maxFileBytes":10,"acceptedExtensions":["pdf"],"linkedEpisodes":[],"deletedCount":${deleted.size}}""")
                parts.isEmpty() -> Answer.data("""{"documents":[${live.joinToString(",") { row(it) }}],"nextCursor":null}""")
                parts == "deleted" -> listFailure ?: Answer(
                    200,
                    """{"data":{"documents":[${(deleted.map { row(it) } + listOfNotNull(brokenRow)).joinToString(",")}],"graceDays":30},"error":null,""" +
                        """"meta":{"truncated":$truncated,"limit":200}}""",
                )
                parts.endsWith("/restore") -> restoreRefusal ?: if (id in deleted) {
                    deleted = deleted - id
                    live = live + id
                    Answer.data(row(id))
                } else {
                    Answer.refusal(409, "documents.inbound.restoreGone")
                }
                parts.endsWith("/purge") -> when (id) {
                    in live -> Answer.refusal(409, "documents.inbound.notDeleted")
                    in deleted -> {
                        deleted = deleted - id
                        Answer.data("""{"id":"$id","purged":true}""")
                    }
                    else -> Answer.refusal(404, "documents.inbound.notFound")
                }
                else -> Answer(500)
            }
        }
    }

    // MARK: - The list

    @Test
    fun `the list says how long a document stays and where it is cut`() = onMain {
        val vault = Vault(live = listOf("d-live"), deleted = listOf("d1"))
        vault.truncated = true
        vault.brokenRow = """{"kind":"OTHER","title":"no id"}"""
        vault.trash.load()
        assertEquals(Phase.loaded, vault.trash.phase)
        assertEquals(listOf("d1"), vault.trash.rows.map { it.id })
        assertEquals("Doc d1", vault.trash.rows.single().resolvedTitle)
        assertEquals(30, vault.trash.graceDays)
        assertTrue(vault.trash.isTruncated)
        assertEquals(200, vault.trash.cap?.limit)
        vault.truncated = false
        vault.trash.load()
        assertFalse(vault.trash.isTruncated)
        vault.store.load()
        assertEquals("the vault counts them with its space", 1, vault.store.usage?.deletedCount)
    }

    @Test
    fun `a switched off module, a list of somebody else and a failure are three things`() = onMain {
        val vault = Vault(live = emptyList(), deleted = emptyList())
        for ((answer, phase) in listOf(
            Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"inboundDocuments"}}""") to Phase.moduleOff,
            Answer.refusal(403, "auth.forbidden") to Phase.notOffered,
            Answer(422, """{"data":null,"error":"boom"}""") to Phase.failed,
        )) {
            vault.listFailure = answer
            vault.trash.load()
            assertEquals(phase, vault.trash.phase)
        }
    }

    // MARK: - Back into the vault

    @Test
    fun `a restored document is back in the vault`() = onMain {
        val vault = Vault(live = listOf("d-live"), deleted = listOf("d-old"))
        vault.store.load()
        vault.trash.load()
        assertTrue(vault.trash.restore(vault.trash.rows.single()))
        assertEquals(setOf("d-live", "d-old"), vault.store.documents.map { it.id }.toSet())
        assertEquals(0, vault.store.usage?.deletedCount)
        assertEquals(0, vault.trash.rows.size)
        assertNull(vault.trash.outcome)
        assertTrue("POST /api/documents/inbound/d-old/restore" in server.asked)
    }

    @Test
    fun `a copy that is there already keeps the row, a document that is gone takes it away`() = onMain {
        val vault = Vault(live = emptyList(), deleted = listOf("d-copy"))
        vault.trash.load()
        vault.restoreRefusal = Answer.refusal(409, "documents.inbound.restoreDuplicate")
        assertFalse(vault.trash.restore(vault.trash.rows.single()))
        assertEquals(localized("documents.trash.restoreDuplicate"), vault.trash.outcome)
        assertEquals(listOf("d-copy"), vault.trash.rows.map { it.id })
        vault.restoreRefusal = Answer.refusal(409, "documents.inbound.restoreGone")
        vault.deleted = emptyList()
        assertFalse(vault.trash.restore(vault.trash.rows.single()))
        assertEquals(localized("documents.error.purged"), vault.trash.outcome)
        assertEquals(0, vault.trash.rows.size)
    }

    // MARK: - Gone for good

    @Test
    fun `for good means the row, the question and the count`() = onMain {
        val vault = Vault(live = listOf("d-live"), deleted = listOf("d-a", "d-b"))
        vault.store.load()
        vault.trash.load()
        vault.trash.confirmingPurgeID = "d-a"
        assertFalse("the question sends nothing", server.asked.any { it.endsWith("/purge") })
        assertTrue(vault.trash.purge(vault.trash.rows.first { it.id == "d-a" }))
        assertTrue("POST /api/documents/inbound/d-a/purge" in server.asked)
        assertNull(vault.trash.confirmingPurgeID)
        assertEquals(listOf("d-b"), vault.trash.rows.map { it.id })
        assertEquals(1, vault.store.usage?.deletedCount)
        assertEquals(listOf("d-live"), vault.store.documents.map { it.id })
    }

    @Test
    fun `one that was restored elsewhere is shown where it is now`() = onMain {
        val vault = Vault(live = emptyList(), deleted = listOf("d-back"))
        vault.store.load()
        vault.trash.load()
        vault.deleted = emptyList()
        vault.live = listOf("d-back")
        vault.trash.confirmingPurgeID = "d-back"
        assertFalse(vault.trash.purge(vault.trash.rows.single()))
        assertEquals(localized("documents.trash.notDeleted"), vault.trash.outcome)
        assertEquals(0, vault.trash.rows.size)
        assertNull(vault.trash.confirmingPurgeID)
        assertEquals(listOf("d-back"), vault.store.documents.map { it.id })
        assertEquals(0, vault.store.usage?.deletedCount)
    }

    @Test
    fun `a purge that finds nothing got what it asked for`() = onMain {
        val vault = Vault(live = emptyList(), deleted = listOf("d-x"))
        vault.trash.load()
        vault.deleted = emptyList()
        assertFalse(vault.trash.purge(vault.trash.rows.single()))
        assertNull(vault.trash.outcome)
        assertEquals(0, vault.trash.rows.size)
    }

    // MARK: - What the codes mean

    @Test
    fun `each refusal by its code`() {
        fun refusal(status: Int, code: String?, purging: Boolean) =
            DocumentsRepository.trashRefusal(HLError.Server(status = status, code = code, message = ""), purging = purging)
        assertEquals(DocumentTrashRefusal.duplicateExists, refusal(409, "documents.inbound.restoreDuplicate", purging = false))
        assertEquals(DocumentTrashRefusal.gone, refusal(409, "documents.inbound.restoreGone", purging = false))
        assertEquals(DocumentTrashRefusal.notDeleted, refusal(409, "documents.inbound.notDeleted", purging = true))
        assertEquals(DocumentTrashRefusal.notFound, refusal(404, "documents.inbound.notFound", purging = true))
        assertEquals(DocumentTrashRefusal.gone, refusal(409, "something.else", purging = false))
        assertEquals(DocumentTrashRefusal.notDeleted, refusal(409, "something.else", purging = true))
        assertNull(refusal(500, null, purging = true))
        assertNull(DocumentsRepository.trashRefusal(HLError.Offline, purging = false))
        assertEquals(
            localized("documents.trash.purgeFailed"),
            DocumentsTrashStore.message(`for` = null, purging = true, error = HLError.Server(status = 500, code = null, message = "")),
        )
    }
}

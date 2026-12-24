package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.repositories.DocumentAIConsentLease
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.thrownBy
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page of the vault: what it shows after a load, what a model may do, and a file that was there already. */
class DocumentsStoreTests : StoreTest() {
    private val store by lazy {
        val lease = DocumentAIConsentLease(ownerUserID = "hermetic-user", bearerToken = "lease", scope = DocumentAIConsentLease.Scope.ServerManaged)
        DocumentsStore(DocumentsRepository(world.api, externalAIConsent = DocumentAIConsentLeaseProvider { lease }))
    }

    private fun usage(assist: String = "") = Answer.data(
        """{"usedBytes":0,"quotaBytes":1000,"maxFileBytes":500,"acceptedExtensions":[".pdf"],"linkedEpisodes":[{"episodeId":"e1","name":"Grippe"}]$assist}""",
    )

    private fun document(id: String) =
        """{"id":"$id","kind":"LAB_RESULT","title":"Labor","filename":"lab.pdf","mimeType":"application/pdf","byteSize":10,"status":"STORED",
         "documentDate":"2026-05-01","servingClass":"inline","createdAt":"2026-05-01T09:00:00.000Z","updatedAt":"2026-05-01T09:00:00.000Z"}"""

    private fun serve(usage: Answer = usage(), other: (RecordedRequest) -> Answer? = { null }) {
        server.answer = { request ->
            when {
                request.url.encodedPath == "/api/documents/inbound/usage" -> usage
                else -> other(request) ?: Answer.data("""{"documents":[${document("d1")}],"nextCursor":null}""")
            }
        }
    }

    private fun index(indexed: Int) = ""","assistAvailable":true,"contentIndex":{"enabled":true,"indexedCount":$indexed,"totalCount":2}"""

    @Test
    fun `a load brings the list, how full the vault is, and what it can be narrowed by`() = onMain {
        serve()
        store.load()
        assertEquals(listOf("d1"), store.documents.map { it.id })
        assertEquals(1000L, store.usage?.quotaBytes)
        assertEquals(listOf("Grippe"), store.conditionChips.map { it.name })
        assertEquals(listOf(2026), store.years)
        assertFalse(store.isDisabled)
        store.toggleSelection("d1")
        store.clearOnLogout()
        assertEquals(0, store.documents.size + store.selection.size)
        assertNull(store.usage)
    }

    @Test
    fun `a vault that is switched off is empty and says so`() = onMain {
        server.answer = { Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"inboundDocuments"}}""") }
        store.load()
        assertTrue(store.isDisabled)
        assertEquals(0, store.documents.size)
    }

    @Test
    fun `an older server cannot read documents, a newer one says how many it has read`() = onMain {
        serve()
        store.load()
        assertFalse(store.assistAvailable || store.contentIndexEnabled)
        serve(usage(index(indexed = 1)))
        store.load()
        assertTrue(store.assistAvailable && store.contentIndexEnabled)
        assertEquals(true, store.usage?.contentIndex?.hasUnindexed)

        serve(usage(index(indexed = 2))) { request ->
            Answer.data("""{"documentId":"d1","indexed":true,"tokenCount":9}""").takeIf { request.url.encodedPath == "/api/documents/inbound/d1/index" }
        }
        assertNull(thrownBy { assertTrue(store.indexContent(id = "d1").indexed) })
        assertEquals("the count is read again", false, store.usage?.contentIndex?.hasUnindexed)
    }

    @Test
    fun `a file that was there already lights up in the list`() = onMain {
        serve { request ->
            Answer(200, """{"data":${document("dup")},"meta":{"duplicate":true},"error":null}""").takeIf { request.method == "POST" }
        }
        store.upload(DocumentUploadDraft("PDF".encodeUtf8(), filename = "f.pdf", mimeType = "application/pdf"))
        assertEquals("dup", store.highlightedDocumentId)
        assertNull(store.lastUploadError)
        assertEquals(0, store.uploadingCount)
    }
}

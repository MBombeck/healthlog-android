package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentServingClass
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentUsage
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.decodeJSON
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The vault against the contract of the server: what it answers, what an upload means and which refusal is which. */
class DocumentsRepositoryTests : StoreTest() {
    private val repo by lazy { DocumentsRepository(world.api) }

    private fun document(id: String, kind: String = "OTHER", size: String = "3", serving: String = "inline", more: String = "") =
        """{"id":"$id","kind":"$kind","title":null,"filename":null,"mimeType":"application/pdf","byteSize":$size,"status":"STORED",
         "providerType":null,"reportDate":null,"documentDate":"2026-03-04","errorReason":null,"factCount":0,"pendingCount":0,
         "conditionLinks":[{"episodeId":"e1","name":"Grippe"}],"servingClass":"$serving","createdAt":"2026-03-04T09:00:00.000Z",
         "updatedAt":"2026-03-04T09:00:00.000Z"$more}"""

    // MARK: - Decoding

    @Test
    fun `a kind nobody knows is OTHER, and a way to show it nobody knows is only handed over`() {
        val dto = decodeJSON<InboundDocument>(document("d1", kind = "NEW_SERVER_KIND", size = "12345", serving = "FUTURE_CLASS").encodeToByteArray())
        assertEquals(DocumentKind.other, dto.kind)
        assertEquals(DocumentServingClass.attachment, dto.servingClass)
        assertEquals(12345L, dto.byteSize)
        assertEquals("2026-03-04", dto.documentDate)
        assertEquals("Grippe", dto.conditionLinks.first().name)
    }

    @Test
    fun `a size with a fraction or in quotes is a size`() {
        for (size in listOf("2048.0", "\"2048\"")) {
            val dto = decodeJSON<InboundDocument>(document("d2", size = size).encodeToByteArray())
            assertEquals(size, 2048L, dto.byteSize)
            assertEquals(DocumentServingClass.`inline`, dto.servingClass)
            assertNull(dto.resolvedTitle)
        }
    }

    @Test
    fun `a single document lies in one object with what was read from it`() {
        val facts = """,
         "facts":[{"id":"f1","factType":"OBSERVATION","status":"PENDING","confidence":0.4,"needsReview":true,
         "data":{"label":"Hämoglobin","value":13.2},"provenance":{"sourceText":"Hb 13.2","page":1,"confidence":0.4},
         "committedRecordId":null,"committedRecordType":null}]"""
        val dto = decodeJSON<InboundDocumentDetail>(document("d3", more = facts).encodeToByteArray())
        assertEquals("d3", dto.document.id)
        assertEquals(1, dto.facts.size)
        assertTrue(dto.facts.first().needsReview)
        assertEquals("Hämoglobin", dto.facts.first().summaryLabel)
    }

    // MARK: - The list

    @Test
    fun `the list is narrowed by the server, each kind by itself`() = onMain {
        server.answer = { Answer.data("""{"documents":[],"nextCursor":null}""") }
        val page = repo.list(DocumentListFilter(q = "Blut", kinds = listOf(DocumentKind.labResult, DocumentKind.imaging), episodeId = "e9", year = 2026))
        assertEquals(0, page.documents.size)
        assertNull(page.nextCursor)
        val url = server.requests.single().url
        assertEquals("/api/documents/inbound", url.encodedPath)
        assertEquals(listOf("LAB_RESULT", "IMAGING"), url.queryParameterValues("kind"))
        assertEquals(
            listOf("Blut", "e9", "2026", "documentDate", "desc"),
            listOf("q", "episodeId", "year", "sort", "order").map { url.queryParameter(it) },
        )
    }

    @Test
    fun `how full the vault is`() = onMain {
        server.answer = {
            Answer.data(
                """{"usedBytes":800,"quotaBytes":1000,"maxFileBytes":500,"acceptedExtensions":[".pdf",".jpg"],"linkedEpisodes":[{"episodeId":"e1","name":"Grippe"}]}""",
            )
        }
        val usage = repo.usage()
        assertEquals(200L, usage.remainingBytes)
        assertEquals(500L, usage.maxFileBytes)
        assertTrue(".pdf" in usage.acceptedExtensions)
        assertEquals(0.8, usage.usedFraction, 0.0)
    }

    @Test
    fun `every narrowing counts, each kind by itself`() {
        val filter = DocumentListFilter(q = "x", kinds = listOf(DocumentKind.labResult, DocumentKind.imaging), episodeId = "e1", year = 2026)
        assertTrue(filter.isActive)
        assertEquals(5, filter.activeCount)
        assertEquals(0, DocumentListFilter().activeCount)
    }

    // MARK: - Uploads

    private fun draft(size: Int = 3, name: String = "f.pdf") =
        DocumentUploadDraft(data = ByteArray(size).toByteString(), filename = name, mimeType = "application/pdf")

    private fun usage(used: Long, quota: Long, file: Long) =
        DocumentUsage(usedBytes = used, quotaBytes = quota, maxFileBytes = file, acceptedExtensions = emptyList(), linkedEpisodes = emptyList())

    @Test
    fun `what is too much never leaves the device`() = onMain {
        assertEquals(
            DocumentUploadError.FileTooLarge(maxFileBytes = 10),
            thrownBy { repo.upload(draft(100), usage = usage(used = 0, quota = 1_000_000, file = 10)) },
        )
        assertEquals(
            DocumentUploadError.QuotaExceeded(quotaBytes = 1000, usedBytes = 950),
            thrownBy { repo.upload(draft(100), usage = usage(used = 950, quota = 1000, file = 1_000_000)) },
        )
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `a file that was there already is told from a new one`() = onMain {
        server.answer = { Answer(200, """{"data":${document("dup1")},"meta":{"duplicate":true},"error":null}""") }
        val again = repo.upload(draft(), usage = null)
        assertTrue(again.isDuplicate)
        assertEquals("dup1", again.document.id)
        val sent = server.requests.single()
        assertEquals("POST /api/documents/inbound", server.asked.single())
        assertFalse(sent.headers["Idempotency-Key"].isNullOrEmpty())
        assertTrue("multipart/form-data" in sent.headers["Content-Type"].orEmpty())

        server.answer = { Answer(201, """{"data":${document("new1")},"error":null}""") }
        val new = repo.upload(draft(), usage = null)
        assertFalse(new.isDuplicate)
        assertEquals("new1", new.document.id)
    }

    @Test
    fun `the parts of an upload are written as the server reads them`() {
        val draft = DocumentUploadDraft(
            data = ByteString.of(1, 2, 3), filename = "f.pdf", mimeType = "application/pdf", title = "Brief", kind = DocumentKind.imaging,
            documentDate = "2026-03-04", episodeIds = listOf("e1", "e2"), defersAIRead = true,
        )
        val lines = DocumentsRepository.multipartBody(draft, boundary = "B").decodeToString().split("\r\n")
        assertEquals("--B", lines.first())
        assertEquals(listOf("--B--", ""), lines.takeLast(2))
        assertEquals("""Content-Disposition: form-data; name="file"; filename="f.pdf"""", lines[1])
        val fields = lines.windowed(3).filter { "form-data" in it[0] && "filename" !in it[0] }
            .map { it[0].substringAfter("name=\"").dropLast(1) to it[2] }
        assertEquals(
            listOf("title" to "Brief", "kind" to "IMAGING", "documentDate" to "2026-03-04", "episodeIds" to "e1", "episodeIds" to "e2", "aiRead" to "defer"),
            fields,
        )
    }

    @Test
    fun `a type the vault does not take`() = onMain {
        server.answer = { Answer(415, """{"data":null,"error":"unsupported"}""") }
        assertEquals(DocumentUploadError.UnsupportedType, thrownBy { repo.upload(draft(name = "x.bin"), usage = null) })
    }

    // MARK: - Back again, and many at once

    @Test
    fun `a document that is there again cannot be restored`() = onMain {
        server.answer = { Answer(409, """{"data":null,"error":"duplicate exists","meta":{"errorCode":"conflict"}}""") }
        assertTrue(DocumentsRepository.isRestoreConflict(checkNotNull(thrownBy { repo.restore(id = "d1") })))
    }

    @Test
    fun `many at once are answered one by one`() = onMain {
        server.answer = { Answer.data("""{"results":[{"id":"a","ok":true,"error":null},{"id":"b","ok":false,"error":"notFound"}]}""") }
        val response = repo.bulk(ids = listOf("a", "b"), action = DocumentBulkAction.delete)
        assertEquals("POST /api/documents/inbound/bulk", server.asked.single())
        assertEquals(1 to 1, response.okCount to response.failedCount)
        assertEquals("notFound", response.results.first { it.id == "b" }.error)
    }

    @Test
    fun `an area that is switched off is known as that`() = onMain {
        server.answer = { Answer(403, """{"data":null,"error":"disabled","meta":{"errorCode":"module.disabled","module":"inboundDocuments"}}""") }
        assertTrue(DocumentsRepository.isModuleDisabled(checkNotNull(thrownBy { repo.list() })))
    }
}

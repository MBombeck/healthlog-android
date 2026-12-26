package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.documents.DocumentUploadDuplicate
import dev.healthlog.android.models.documents.DocumentUploadPreset
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.models.imaging.ImagingExamList
import dev.healthlog.android.models.imaging.ImagingExamPatch
import dev.healthlog.android.models.imaging.ImagingExamWire
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingModule
import dev.healthlog.android.models.imaging.ImagingPermissions
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.stores.ImagingStore
import dev.healthlog.android.stores.RecordRefreshResult
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Imaging exams: what the server answers, the patch of an edit, whose record they are in, and their files in the vault. */
class ImagingExamTests : StoreTest() {
    private val list = """{"exams":[
      {"id":"ex2","modality":"MRI","performedAt":"2026-11-02T00:00:00.000Z","side":"LEFT","bodyPart":"Knie",
       "facility":"Radiologie am Markt","requestingDoctor":"Dr. Weber","conclusion":"Innenmeniskus, kein Riss.",
       "documents":[
         {"id":"d1","label":"MRT-Befund","date":"2026-11-02T00:00:00.000Z","mimeType":"application/pdf","redacted":false},
         {"id":"d2","label":null,"date":null,"mimeType":null,"redacted":true}
       ],"createdAt":"2026-11-02T10:00:00.000Z","updatedAt":"2026-11-02T10:00:00.000Z"},
      {"id":"ex1","modality":"PET_CT","performedAt":"2025-03-14T00:00:00.000Z","side":"SIDEWAYS","bodyPart":"  ",
       "facility":null,"requestingDoctor":null,"conclusion":null,"documents":[]},
      {"modality":"CT","performedAt":"broken, no id"}
    ]}"""
    private val exams by lazy { decodeJSON<ImagingExamList>(list.encodeToByteArray()).exams }

    // MARK: - Decoding

    @Test
    fun `an unknown type is kept, a hidden file stays hidden, and a broken row costs only itself`() {
        assertEquals(listOf("ex2", "ex1"), exams.map { it.id })
        val (knee, pet) = exams
        assertEquals(ImagingModality.Mri to ImagingSide.left, knee.modality to knee.side)
        assertEquals(listOf(true, false), knee.documents.map { it.isVisible })
        assertEquals(ImagingModality.Unrecognized("PET_CT"), pet.modality)
        assertEquals("PET_CT", pet.modality.wire)
        assertEquals(ImagingModality.Other.label, pet.modality.label)
        assertNull(pet.side)
        assertNull("blanks are no text", pet.bodyPart)
        assertEquals("${ImagingModality.Mri.label}, Knie ${ImagingSide.left.label}", knee.title)
        assertEquals(ImagingModality.Other.label, pet.title)
        assertEquals("2026-11-02", knee.dayKey)
        assertTrue("without a word about it and without a name it is hidden", decodeJSON<ImagingExamDocument>("""{"id":"d9"}""".encodeToByteArray()).redacted)
    }

    // MARK: - The patch

    private fun edit(
        exam: ImagingExam,
        side: ImagingSide? = exam.side,
        bodyPart: String? = exam.bodyPart,
        facility: String? = exam.facility,
        conclusion: String? = exam.conclusion,
        documentIds: List<String> = exam.documents.map { it.id },
    ) = ImagingExamPatch(
        from = exam, modality = exam.modality, day = checkNotNull(exam.dayKey), side = side, bodyPart = bodyPart, facility = facility,
        requestingDoctor = exam.requestingDoctor, conclusion = conclusion, documentIds = documentIds, dateOnly = false,
    )

    private fun wire(patch: ImagingExamPatch): JsonObject = Json.parseToJsonElement(encodeJSON(patch).decodeToString()).jsonObject

    @Test
    fun `only what changed goes out, an emptied text as null and the files as a whole list`() {
        val (knee, pet) = exams
        assertTrue(edit(knee).isEmpty)
        assertEquals(
            mapOf(
                "side" to JsonNull, "facility" to JsonNull, "conclusion" to JsonPrimitive("Kein Riss, Erguss."),
                "documentIds" to JsonArray(listOf(JsonPrimitive("d2"))),
            ),
            wire(edit(knee, side = null, facility = "   ", conclusion = "Kein Riss, Erguss.", documentIds = listOf("d2"))).toMap(),
        )
        assertEquals("none at all", mapOf("documentIds" to JsonArray(emptyList())), wire(edit(knee, documentIds = emptyList())).toMap())
        assertEquals("a type nobody knows outlives the edit", mapOf("bodyPart" to JsonPrimitive("Thorax")), wire(edit(pet, bodyPart = "Thorax")).toMap())
    }

    @Test
    fun `an older server gets midnight UTC of the day`() {
        assertEquals("2026-11-02T00:00:00.000Z", ImagingExamWire.performedAt(forDay = "2026-11-02", dateOnly = false))
        assertEquals("2026-11-02", ImagingExamWire.performedAt(forDay = "2026-11-02", dateOnly = true))
    }

    // MARK: - The store

    private val body = ImagingExamCreate(
        modality = "CT", performedAt = "2026-11-20", side = null, bodyPart = null, facility = null, requestingDoctor = null, conclusion = null,
        documentIds = emptyList(),
    )

    @Test
    fun `a second try goes out under the first key`() = onMain {
        val store = ImagingStore(ImagingRepository(world.api))
        val attempt = CreateAttempt<ImagingExamCreate>()
        server.answer = { Answer(500, """{"data":null,"error":"boom"}""") }
        assertNull(store.create(body, attempt))
        assertNotNull(store.lastError)
        server.answer = { Answer(201, """{"data":{"id":"new","modality":"CT","performedAt":"2026-11-20T00:00:00.000Z","documents":[]},"error":null}""") }
        assertEquals("new", store.create(body, attempt)?.id)
        assertEquals(listOf("new"), store.exams.map { it.id })
        assertEquals("one key", 1, server.requests.map { it.headers["Idempotency-Key"] }.toSet().size)
    }

    @Test
    fun `an exam read by itself stands on its page and does not pass for the list`() = onMain {
        val store = ImagingStore(ImagingRepository(world.api))
        val exam = """{"id":"ex9","modality":"CT","performedAt":"2026-11-20T00:00:00.000Z","documents":[]}"""
        server.answer = { Answer.data(exam) }
        assertEquals(RecordRefreshResult.read, store.refresh(id = "ex9"))
        assertEquals("ex9", store.exam(id = "ex9")?.id)
        assertEquals(0, store.exams.size)
        assertFalse(store.hasLoaded)
        server.answer = { Answer(500, """{"data":null,"error":"boom"}""") }
        assertEquals(RecordRefreshResult.failed, store.refresh(id = "ex9"))
        assertNotNull(store.exam(id = "ex9"))
        server.answer = { Answer.refusal(404, "imaging.notFound") }
        assertEquals(RecordRefreshResult.gone, store.refresh(id = "ex9"))
        assertNull(store.exam(id = "ex9"))
    }

    @Test
    fun `the newest first, one that is gone already is deleted, and a sign-out takes all`() = onMain {
        val store = ImagingStore(ImagingRepository(world.api))
        server.answer = { Answer.data(list) }
        store.load()
        assertEquals(listOf("ex2", "ex1"), store.exams.map { it.id })
        server.answer = { Answer.refusal(404, "imaging.notFound") }
        assertTrue(store.delete(store.exams.first()))
        assertEquals(listOf("ex1"), store.exams.map { it.id })
        store.clearOnLogout()
        assertEquals(0, store.exams.size)
        assertFalse(store.hasLoaded)
        assertNull(store.lastError)
    }

    // MARK: - Whose record

    private fun entry(level: String, kind: String, sections: String, writes: Boolean) = decodeJSON<AccountAccessEntry>(
        """{"accountId":"a","username":"x","level":"$level","recordKind":"$kind","sections":[$sections],"canWrite":$writes}""".encodeToByteArray(),
    )

    @Test
    fun `who may write adds, who may manage changes, and only a guardian uploads`() {
        val both = "\"labs\",\"documents\""
        assertEquals(ImagingPermissions.owner, ImagingPermissions.of(active = null))
        assertEquals(
            ImagingPermissions(canAdd = false, canManage = false, canPickDocuments = false, canUploadDocuments = false),
            ImagingPermissions.of(entry("read", "shared", "\"labs\"", writes = false)),
        )
        assertEquals(
            ImagingPermissions(canAdd = true, canManage = false, canPickDocuments = true, canUploadDocuments = false),
            ImagingPermissions.of(entry("write", "shared", both, writes = true)),
        )
        assertEquals(
            ImagingPermissions(canAdd = true, canManage = true, canPickDocuments = true, canUploadDocuments = true),
            ImagingPermissions.of(entry("manage", "managed", both, writes = true)),
        )
        assertFalse(ImagingPermissions.of(entry("manage", "shared", "\"medications\"", writes = true)).canAdd)
    }

    @Test
    fun `what a route needs`() {
        val section = APIClient.RecordRoute.Section(AccountAccessSection.labs)
        val manage = APIClient.RecordRoute.Manage(AccountAccessSection.labs)
        for ((path, method, need) in listOf(
            Triple("/api/imaging", HTTPMethod.get, section), Triple("/api/imaging", HTTPMethod.post, section),
            Triple("/api/imaging/ex1", HTTPMethod.get, section), Triple("/api/imaging/ex1", HTTPMethod.patch, manage),
            Triple("/api/imaging/ex1", HTTPMethod.delete, manage), Triple("/api/imaging/ex1", HTTPMethod.post, manage),
        )) {
            assertEquals("$method $path", need, APIClient.recordRoute(path, method))
        }
    }

    @Test
    fun `the page is there only when the server has it and nobody switched it off`() {
        assertFalse(ImagingModule.isAvailable(modules = mapOf("imaging" to false), featureKeys = "records.imaging"))
        assertFalse(ImagingModule.isAvailable(modules = null, featureKeys = null))
        assertTrue(ImagingModule.isAvailable(modules = null, featureKeys = "records.imaging"))
    }

    // MARK: - Files

    @Test
    fun `a file of an exam is filed on its day and read by no model`() {
        fun parts(preset: DocumentUploadPreset) =
            DocumentsRepository.multipartBody(preset.draft("pdf".encodeUtf8(), filename = "a.pdf", mimeType = "application/pdf"), boundary = "B").decodeToString()
        val exam = parts(DocumentUploadPreset.imaging(day = "2026-11-02"))
        for (part in listOf("name=\"kind\"\r\n\r\nIMAGING\r\n", "name=\"documentDate\"\r\n\r\n2026-11-02\r\n", "name=\"aiRead\"\r\n\r\ndefer\r\n")) {
            assertTrue(part, part in exam)
        }
        assertFalse("aiRead" in parts(DocumentUploadPreset.vault))
    }

    @Test
    fun `a file that is there already is linked by its id`() = onMain {
        val repo = DocumentsRepository(world.api)
        val draft = DocumentUploadPreset.imaging(day = "2026-11-02").draft("pdf".encodeUtf8(), filename = "a.pdf", mimeType = "application/pdf")
        server.answer = { Answer(409, """{"data":null,"error":"Duplicate","meta":{"reason":"duplicateExists","existingId":"doc-old"}}""") }
        assertEquals(DocumentUploadDuplicate(existingId = "doc-old"), thrownBy { repo.upload(draft, usage = null) })
        server.answer = { Answer(200, """{"data":{"id":"doc-same","kind":"IMAGING","status":"STORED"},"meta":{"duplicate":true},"error":null}""") }
        val outcome = repo.upload(draft, usage = null)
        assertEquals(true to "doc-same", outcome.isDuplicate to outcome.document.id)
    }
}

// Left out: the draft of the sheet, the tab of the wide layout and the FHIR report. They come with their pages.

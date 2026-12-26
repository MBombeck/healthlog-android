package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.util.decodeJSON
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `DocumentFactsReviewStoreTests.swift`: the review against what the server says, through the real client and without consent for a model. */
class DocumentFactsReviewStoreTests : StoreTest() {
    private val clear = """{"label":"Hb","value":13.2,"unit":"g/dL"}"""
    private val unsure = """{"label":"CRP","value":3,"unit":"mg/L"}"""
    private val drug = fact("drug", "MEDICATION_STATEMENT", """{"name":"Ramipril","dose":"5 mg"}""")
    private var facts = listOf(
        fact("clear", data = clear), fact("unsure", data = unsure, needsReview = true), drug,
        fact("done", data = """{"label":"TSH","value":1,"unit":"mU/L"}""", status = "APPROVED"), fact("future", "PROCEDURE", "{}"),
    )

    /** From the second read on. */
    private var later: List<String>? = null

    /** Null is an answer that is cut off. */
    private var confirm: String? = "{}"
    private var editStatus = 200
    private val documents by lazy { DocumentsStore(DocumentsRepository(api = world.api)) }

    private fun fact(
        id: String,
        type: String = "OBSERVATION",
        data: String,
        status: String = "PENDING",
        needsReview: Boolean = false,
        record: String? = null,
        marker: String = "",
    ) = """{"id":"$id","factType":"$type","status":"$status","confidence":0.9,"needsReview":$needsReview,"data":$data,"provenance":{"sourceText":"","anchored":true,"page":null,"confidence":0.9},"committedRecordId":null,"committedRecordType":${record?.let { "\"$it\"" }}$marker}"""

    private fun taken(id: String, data: String) = fact(id, data = data, status = "APPROVED", record = "labResult")

    private fun detail(facts: List<String>) =
        """{"id":"d1","kind":"LAB_RESULT","title":"Labor","filename":"lab.pdf","mimeType":"application/pdf","byteSize":10,"status":"EXTRACTED","providerType":null,"reportDate":"2026-10-21","documentDate":null,"errorReason":null,"factCount":4,"pendingCount":3,"conditionLinks":[],"servingClass":"inline","createdAt":"2026-10-21T09:00:00.000Z","updatedAt":"2026-10-21T09:00:00.000Z","facts":[${facts.joinToString(",")}]}"""

    private suspend fun review(labs: List<LabResultDTO> = emptyList()): DocumentFactsReviewStore {
        server.answer = { request ->
            when (request.method) {
                "PATCH" -> if (editStatus != 200) Answer(editStatus, """{"data":null,"error":"no"}""")
                else Answer.data(fact(request.url.encodedPath.substringAfterLast('/'), data = request.body?.utf8().orEmpty()))
                "POST" -> confirm?.let { Answer.data(it) } ?: Answer(200, """{"data":{"appr""")
                else -> Answer.data(detail(if (server.requests.count { it.method == "GET" } == 1) facts else later ?: facts))
            }
        }
        return DocumentFactsReviewStore("d1", documents, labs = { labs }, filesUndatedByDocument = true).apply { load() }
    }

    private fun lab(analyte: String, day: String) = decodeJSON<LabResultDTO>(
        """{"id":"l","analyte":"$analyte","value":13,"unit":"g/dL","takenAt":"${day}T12:00:00.000Z","source":"MANUAL","hasNote":false,"rangeStatus":"UNKNOWN","createdAt":"${day}T12:00:00.000Z","updatedAt":"${day}T12:00:00.000Z"}"""
            .encodeToByteArray(),
    )

    private fun bodies(method: String): List<JsonObject> =
        server.requests.filter { it.method == method }.map { Json.parseToJsonElement(it.body?.utf8().orEmpty()).jsonObject }

    private fun decisions(): Map<String, String> = (bodies("POST").last().getValue("decisions") as JsonArray).associate {
        it.jsonObject.getValue("factId").jsonPrimitive.content to it.jsonObject.getValue("action").jsonPrimitive.content
    }

    private fun DocumentFactsReviewStore.decide(id: String, decision: DocumentFactDraft.Decision) = change(id) { it.copy(decision = decision) }
    private fun DocumentFactsReviewStore.enter(id: String, change: DocumentFactDraft.Fields.() -> DocumentFactDraft.Fields) =
        change(id) { it.copy(fields = it.fields.change()) }
    private fun approved(vararg ids: String) =
        """{"approved":[${ids.joinToString(",") { """{"factId":"$it","recordType":"labResult","recordId":"l1"}""" }}],"rejected":[],"needsReview":[],"failed":[]}"""

    @Test
    fun `it shows what is still pending and known, and opening it writes nothing`() = onMain {
        val review = review()
        assertEquals(listOf("clear", "unsure", "drug"), review.rows.map { it.id })
        assertEquals(listOf("GET /api/documents/inbound/d1"), server.asked)
        assertFalse(review.isDirty)
        assertTrue("the clear value stands on take over", review.canConfirm)
    }

    @Test
    fun `a confirm carries only what was decided, and an open fact stays`() = onMain {
        confirm = """{"approved":[{"factId":"clear","recordType":"labResult","recordId":"l1"}],"rejected":["drug"],"needsReview":[],"failed":[]}"""
        val review = review()
        val revision = documents.factsRevision
        review.decide("drug", DocumentFactDraft.Decision.reject)
        assertTrue(review.confirm())
        assertEquals(mapOf("clear" to "approve", "drug" to "reject"), decisions())
        assertTrue(bodies("PATCH").isEmpty())
        assertEquals(listOf("unsure"), review.rows.map { it.id })
        assertEquals(setOf("labResult"), review.writtenRecords)
        assertEquals("the page behind it reads itself again", revision + 1, documents.factsRevision)
    }

    @Test
    fun `an unsure value is corrected first, then taken over`() = onMain {
        confirm = approved("unsure")
        val review = review()
        review.decide("clear", DocumentFactDraft.Decision.later)
        review.decide("unsure", DocumentFactDraft.Decision.approve)
        review.enter("unsure") { copy(value = "4") }
        assertTrue(review.confirm())
        val edit = bodies("PATCH").single()
        assertEquals("OBSERVATION", edit.getValue("factType").jsonPrimitive.content)
        assertEquals("4.0", edit.getValue("value").jsonPrimitive.content)
        assertEquals(mapOf("unsure" to "approve"), decisions())
    }

    @Test
    fun `a refused correction holds back its own fact, and the others go`() = onMain {
        confirm = approved("clear")
        editStatus = 422
        val review = review()
        review.decide("unsure", DocumentFactDraft.Decision.approve)
        assertFalse(review.confirm())
        assertEquals(mapOf("clear" to "approve"), decisions())
        assertEquals(DocumentFactDraft.Failure.notSaved, review.rows.first { it.id == "unsure" }.failure)
        assertTrue(review.rows.none { it.id == "clear" })
    }

    @Test
    fun `a value the server could not file stays with its reason`() = onMain {
        confirm = """{"approved":[],"rejected":[],"needsReview":[],"failed":[{"factId":"clear","reason":"observation.unitMismatch"}]}"""
        val review = review()
        assertFalse(review.confirm())
        assertEquals(DocumentFactDraft.Failure.unitMismatch, review.rows.first().failure)
        assertTrue(review.rows.first().showsFields)
    }

    @Test
    fun `without a decision there is nothing to confirm, and an incomplete value cannot go`() = onMain {
        val review = review()
        review.enter("clear") { copy(unit = "") }
        assertFalse(review.canConfirm)
        review.decide("clear", DocumentFactDraft.Decision.later)
        assertFalse(review.canConfirm)
        assertFalse(review.confirm())
        assertTrue(bodies("POST").isEmpty())
    }

    @Test
    fun `a confirm that arrived but was not answered is not called unsaved`() = onMain {
        confirm = null
        later = listOf(taken("clear", clear), taken("unsure", unsure), drug)
        val review = review()
        review.decide("unsure", DocumentFactDraft.Decision.approve)
        assertTrue(review.confirm())
        assertEquals(listOf("drug"), review.rows.map { it.id })
        assertNull(review.message)
        assertEquals("the lab list has to read itself again", setOf("labResult"), review.writtenRecords)
    }

    @Test
    fun `a confirm that did not arrive keeps what was entered`() = onMain {
        confirm = null
        val review = review()
        review.enter("clear") { copy(value = "14") }
        assertFalse(review.confirm())
        assertNotNull(review.message)
        assertEquals(listOf("clear", "unsure", "drug"), review.rows.map { it.id })
        assertEquals("14" to DocumentFactDraft.Decision.approve, review.rows[0].fields.value to review.rows[0].decision)
        assertTrue("the connection failed, not a fact", review.rows.all { it.failure == null })
    }

    @Test
    fun `a fact that was decided before leaves the list`() = onMain {
        confirm = """{"approved":[],"rejected":[],"needsReview":[],"failed":[]}"""
        editStatus = 409
        later = listOf(taken("clear", clear), taken("unsure", unsure))
        val review = review()
        review.decide("unsure", DocumentFactDraft.Decision.approve)
        assertTrue(review.confirm())
        assertTrue(review.rows.isEmpty())
        assertEquals(setOf("labResult"), review.writtenRecords)
    }

    @Test
    fun `facts that were read anew meanwhile are not reported as saved`() = onMain {
        confirm = null
        later = listOf(fact("new", data = clear))
        val review = review()
        assertFalse(review.confirm())
        assertNotNull(review.message)
        assertEquals(listOf("new"), review.rows.map { it.id })
    }

    @Test
    fun `a value kept on that day is marked and starts open, and another day does not count`() = onMain {
        val same = review(labs = listOf(lab("hb", day = "2026-10-21")))
        assertEquals(setOf("clear"), same.repeatedIDs)
        assertEquals(DocumentFactDraft.Decision.later, same.rows[0].decision)
        assertFalse(same.isDirty)
        same.enter("clear") { copy(day = LocalDate.parse("2026-10-22")) }
        assertTrue("the mark follows the day", same.repeatedIDs.isEmpty())
        val other = review(labs = listOf(lab("Hb", day = "2026-10-20")))
        assertTrue(other.repeatedIDs.isEmpty())
        assertEquals(DocumentFactDraft.Decision.approve, other.rows[0].decision)
    }

    @Test
    fun `the same value twice in one document starts open the second time`() = onMain {
        facts = listOf(fact("first", data = clear), fact("second", data = clear))
        val review = review()
        assertEquals(listOf(DocumentFactDraft.Decision.approve, DocumentFactDraft.Decision.later), review.rows.map { it.decision })
        assertEquals(setOf("second"), review.repeatedIDs)
        review.decide("first", DocumentFactDraft.Decision.reject)
        assertTrue(review.repeatedIDs.isEmpty())
    }

    @Test
    fun `another marker can only be chosen where the server says it takes one`() = onMain {
        facts = listOf(fact("old", data = clear), fact("open", data = unsure, marker = ""","biomarkerId":null"""))
        assertEquals(listOf(false, true), review().rows.map { it.fact.takesMarker })
    }
}

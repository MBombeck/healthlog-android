package dev.healthlog.android.stores

import dev.healthlog.android.models.documents.DocumentFactDecision
import dev.healthlog.android.models.documents.ExtractedFact
import dev.healthlog.android.models.documents.ExtractedFactProvenance
import dev.healthlog.android.models.documents.ExtractedFactStatus
import dev.healthlog.android.models.documents.ExtractedFactType
import dev.healthlog.android.models.documents.HLJSONValue
import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.filesUndatedByDocument
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.decodeJSON
import java.time.LocalDate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `DocumentFactDraftTests.swift`: nothing goes out that the person did not decide, and a correction never costs what the document says beside it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en")
class DocumentFactDraftTests {
    private val today = LocalDate.parse("2026-12-13")
    private val hb = mapOf(
        "label" to text("Hämoglobin"), "value" to JsonPrimitive(13.256789), "unit" to text("g/dL"), "code" to text("718-7"),
        "codeSystem" to text("LOINC"), "referenceText" to text("12,0 - 16,0"), "effectiveDate" to text("2026-10-21"),
    )
    private val undated = fact(data = mapOf("label" to text("CRP"), "value" to JsonPrimitive(3.0), "unit" to text("mg/L")))

    private fun text(value: String): HLJSONValue = JsonPrimitive(value)

    private fun fact(
        type: ExtractedFactType = ExtractedFactType.observation,
        needsReview: Boolean = false,
        data: Map<String, HLJSONValue> = hb,
        anchored: Boolean = true,
        biomarkerId: String? = null,
    ) = ExtractedFact(
        id = "f1", factType = type, status = ExtractedFactStatus.pending, confidence = 0.9, needsReview = needsReview, data = data,
        provenance = ExtractedFactProvenance(sourceText = "Hb 13,3", anchored = anchored, page = null, confidence = 0.9),
        committedRecordId = null, committedRecordType = null, biomarkerId = biomarkerId,
    )

    private fun draft(fact: ExtractedFact, mixes: Boolean = false, files: Boolean = true) =
        DocumentFactDraft.of(fact, documentDay = "2026-10-20", mixesSamples = mixes, filesUndatedByDocument = files, today = today)

    private fun DocumentFactDraft.with(change: DocumentFactDraft.Fields.() -> DocumentFactDraft.Fields) = copy(fields = fields.change())

    @Test
    fun `only a clearly read lab value starts on take over`() {
        val later = DocumentFactDraft.Decision.later
        assertEquals(DocumentFactDraft.Decision.approve, draft(fact()).decision)
        assertEquals(later, draft(fact(needsReview = true)).decision)
        assertEquals("no unit, not complete", later, draft(fact(data = mapOf("label" to text("CRP"), "value" to JsonPrimitive(3)))).decision)
        assertEquals(later, draft(fact(ExtractedFactType.condition, data = mapOf("label" to text("Asthma")))).decision)
        assertEquals(later, draft(fact(ExtractedFactType.medicationStatement, data = mapOf("name" to text("Ramipril")))).decision)
        assertEquals(later, draft(fact(), mixes = true).decision)
    }

    @Test
    fun `a value no words of the document stand behind starts open and asks to be compared`() {
        val picture = fact(anchored = false)
        assertEquals(DocumentFactDraft.Decision.later, draft(picture).decision)
        assertTrue(draft(picture).needsCheck)
        assertNull("words nobody found are not shown as the document's", picture.quote)
        assertEquals("Hb 13,3", fact().quote)
        assertFalse(draft(fact()).needsCheck)
        assertFalse(decodeJSON<ExtractedFactProvenance>("""{"sourceText":"CRP 3","page":null,"confidence":0.9}""".encodeToByteArray()).anchored)
    }

    @Test
    fun `a fact left open sends no decision, so it is never discarded in silence`() {
        assertNull(draft(fact()).copy(decision = DocumentFactDraft.Decision.later).wireDecision())
        assertEquals(
            DocumentFactDecision(factId = "f1", action = DocumentFactDecision.Action.reject),
            draft(fact()).copy(decision = DocumentFactDraft.Decision.reject).wireDecision(),
        )
    }

    @Test
    fun `an untouched clear fact needs no correction, and a changed name keeps everything beside it`() {
        assertNull(draft(fact()).correction)
        assertFalse(draft(fact()).isTouched)
        val sent = checkNotNull(draft(fact()).with { copy(name = " Hb ") }.correction)
        assertEquals(hb + mapOf("label" to text("Hb"), "factType" to text("OBSERVATION"), "valueText" to JsonNull), sent)
    }

    @Test
    fun `an unsure fact is vouched for even when nothing was changed`() {
        val unsure = draft(fact(needsReview = true)).copy(decision = DocumentFactDraft.Decision.approve)
        assertTrue(unsure.showsFields)
        assertEquals(JsonPrimitive(13.256789), unsure.correction?.get("value"))
        assertEquals(JsonNull, unsure.correction?.get("valueText"))
    }

    @Test
    fun `a result is a number or words, never both`() {
        val words = checkNotNull(draft(fact()).with { copy(resultType = LabResultType.qualitative, valueText = "negative") }.correction)
        assertEquals(JsonNull to text("negative"), words["value"] to words["valueText"])

        val read = draft(fact(data = mapOf("label" to text("Protein"), "valueText" to text("positive"))))
        assertEquals(LabResultType.qualitative, read.fields.resultType)
        assertNull(read.missing)
        val number = read.with { copy(resultType = LabResultType.numeric) }
        assertEquals(DocumentFactDraft.Missing.content, number.missing)
        assertEquals(DocumentFactDraft.Missing.unit, number.with { copy(value = "30") }.missing)
        val whole = number.with { copy(value = "30", unit = "mg/dL") }
        assertNull(whole.missing)
        val sent = checkNotNull(whole.correction)
        assertEquals(listOf(JsonPrimitive(30.0), JsonNull, text("mg/dL")), listOf(sent["value"], sent["valueText"], sent["unit"]))
    }

    @Test
    fun `a lab value without a day shows the report's and leaves it to a server that files it there`() {
        assertEquals(LocalDate.parse("2026-10-20"), draft(undated).fields.day)
        assertNull(draft(undated).correction)
        assertEquals(text("2026-10-20"), draft(undated, files = false).correction?.get("effectiveDate"))
        assertNull("a day of its own is kept as it is", draft(fact(), files = false).correction)
    }

    @Test
    fun `only a server known to date by the document is trusted with it`() {
        for ((version, expected) in listOf("1.46.1" to false, "1.46.2" to true, "1.50.2" to true, null to false)) {
            val defaults = InMemoryUserDefaults()
            if (version != null) defaults.set(version, forKey = KnownServerVersion.defaultsKey)
            assertEquals(version, expected, DocumentsRepository.filesUndatedByDocument(defaults))
        }
    }

    @Test
    fun `a correction the server took is what the next one is measured against`() {
        val row = draft(fact()).with { copy(value = "14") }.rebased(on = fact(data = hb + ("value" to JsonPrimitive(14.0))))
        assertNull("the server holds it already", row.correction)
        assertEquals("14", row.fields.value)
        assertNotNull("back to the first number is a change again", row.with { copy(value = "13.2") }.correction?.get("value"))
    }

    @Test
    fun `a picked day is sent under the key of its kind, and a medication has none`() {
        val condition = draft(fact(ExtractedFactType.condition, data = mapOf("label" to text("Asthma"), "onsetDate" to JsonNull)))
        assertEquals(today, condition.fields.day)
        assertEquals(text("2020-03-01"), condition.with { copy(day = LocalDate.parse("2020-03-01")) }.correction?.get("onsetDate"))
        assertNull(DocumentFactDraft.dayKey(ExtractedFactType.medicationStatement))
    }

    @Test
    fun `only a marker the person chose is named, and another sample's name is not remembered`() {
        val found = draft(fact(biomarkerId = "bm-hb"))
        assertNull("the server finds its own match again", found.wireDecision()?.biomarkerId)
        val other = found.with { copy(biomarkerId = "bm-other") }
        assertNull("the marker travels with the decision", other.correction)
        assertEquals("bm-other", other.wireDecision()?.biomarkerId)
        assertNull(other.wireDecision()?.rememberAlias)
        assertEquals(false, other.wireDecision(joinsSamples = true)?.rememberAlias)
    }
}

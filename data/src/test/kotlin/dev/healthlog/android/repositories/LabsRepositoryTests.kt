package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultDetailDTO
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.decodeJSON
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lab values and markers against the contract of the server: what it answers, what is asked of it, and which refusal is which. */
class LabsRepositoryTests : StoreTest() {
    private val repo by lazy { LabsRepository(world.api, world.outbox) }

    private fun row(id: String, marker: String?, status: String = "in-range", more: String = "") =
        """{"id":"$id","biomarkerId":${marker?.let { "\"$it\"" }},"panel":null,"analyte":"Glucose","value":5.4,"unit":"mmol/L","referenceLow":3.9,
         "referenceHigh":null,"takenAt":"2026-06-10T08:00:00.000Z","source":"MANUAL","hasNote":true,"rangeStatus":"$status",
         "createdAt":"2026-06-10T08:00:00.000Z","updatedAt":"2026-06-10T08:00:00.000Z"$more}"""

    private val marker = """{"id":"bm-new","name":"Ferritin","unit":"ng/mL","lowerBound":30,"upperBound":null,"panel":"Iron","hasContext":true,
         "context":"fasting only","createdAt":"2026-06-19T08:00:00.000Z","updatedAt":"2026-06-19T08:00:00.000Z"}"""

    // MARK: - Decoding

    @Test
    fun `a value of a marker, and one with a name of its own`() {
        val linked = decodeJSON<LabResultDTO>(row("l1", "bm1").encodeToByteArray())
        assertTrue(linked.isLinked && linked.hasNote)
        assertEquals("bm1", linked.biomarkerId)
        assertEquals(5.4, linked.value)
        assertEquals(LabRangeStatus.inRange, linked.rangeStatus)
        val free = decodeJSON<LabResultDTO>(row("l2", null, status = "totally-new-server-status").encodeToByteArray())
        assertFalse(free.isLinked)
        assertNull(free.referenceHigh)
        assertEquals("a word nobody knows is no failure", LabRangeStatus.unknown, free.rangeStatus)
    }

    @Test
    fun `one value comes with its note, a marker with its context`() {
        val detail = decodeJSON<LabResultDetailDTO>(row("l3", null, status = "below", more = ""","note":"fasting"""").encodeToByteArray())
        assertEquals("fasting" to LabRangeStatus.below, detail.note to detail.rangeStatus)
        val ferritin = decodeJSON<BiomarkerDTO>(marker.encodeToByteArray())
        assertEquals("Ferritin", ferritin.name)
        assertEquals(30.0, ferritin.lowerBound)
        assertNull(ferritin.upperBound)
        assertEquals("fasting only", ferritin.context)
    }

    // MARK: - Reads

    @Test
    fun `the two lists, and a narrowed one`() = onMain {
        server.answer = { Answer.data("""{"results":[${row("l1", "bm1")}],"meta":{"total":42,"limit":100,"offset":0}}""") }
        val page = repo.labs(biomarkerId = "bm1", panel = "Metabolic")
        assertEquals(listOf("Glucose"), page.results.map { it.analyte })
        assertEquals(42, page.meta?.total)
        val url = server.requests.single().url
        assertEquals("/api/labs", url.encodedPath)
        assertEquals(listOf("bm1", "Metabolic", "desc"), listOf("biomarkerId", "panel", "sortDir").map { url.queryParameter(it) })
        server.answer = { Answer.data("""{"biomarkers":[$marker]}""") }
        assertEquals(listOf("Ferritin"), repo.biomarkers().biomarkers.map { it.name })
        assertEquals("GET /api/biomarkers", server.asked.last())
    }

    // MARK: - Refusals

    @Test
    fun `an area that is switched off, and a name that is there already`() = onMain {
        server.answer = { Answer(403, """{"data":null,"error":"Module disabled","meta":{"errorCode":"module.disabled","module":"labs"}}""") }
        assertTrue(LabsRepository.isLabsDisabled(checkNotNull(thrownBy { repo.labs() })))
        server.answer = { Answer(409, """{"data":null,"error":"A biomarker with this name already exists."}""") }
        val twice = checkNotNull(thrownBy { repo.createBiomarker(BiomarkerCreate(name = "Glucose", unit = "mmol/L")) })
        assertTrue(LabsRepository.isDuplicateName(twice))
        assertFalse(LabsRepository.isLabsDisabled(twice))
        assertEquals("a refusal does not wait", 0, world.outbox.pendingCount())
    }

    // MARK: - Writes

    private fun sent(): JsonObject = Json.parseToJsonElement(server.requests.last().body?.utf8().orEmpty()).jsonObject

    @Test
    fun `a new marker, a changed one, a deleted one and values taken back`() = onMain {
        server.answer = { Answer.data(marker) }
        val new = repo.createBiomarker(BiomarkerCreate(name = "Ferritin", unit = "ng/mL", lowerBound = 30.0, upperBound = 300.0, panel = "Iron"))
        assertEquals("bm-new", new.id)
        assertEquals("POST /api/biomarkers", server.asked.last())
        assertFalse(server.requests.last().headers["Idempotency-Key"].isNullOrEmpty())
        assertEquals(setOf("name", "unit", "lowerBound", "upperBound", "panel"), sent().filterValues { it != JsonNull }.keys)

        repo.updateBiomarker("bm-7", BiomarkerPatch(name = "Ferritin", upperBound = RecordPatchField.Set(400.0)))
        assertEquals("PUT /api/biomarkers/bm-7", server.asked.last())
        assertEquals("what was not touched is not named", setOf("name", "upperBound"), sent().keys)

        server.answer = { Answer.data("""{"deleted":true}""") }
        repo.deleteBiomarker("bm-9")
        assertEquals("DELETE /api/biomarkers/bm-9", server.asked.last())
        assertNull("a delete needs no key", server.requests.last().headers["Idempotency-Key"])

        server.answer = { Answer.data("""{"restored":2}""") }
        assertEquals(2, repo.restoreLabs(listOf("l1", "l2")))
        assertEquals("POST /api/labs/restore", server.asked.last())
        assertEquals(0, world.outbox.pendingCount())
    }
}

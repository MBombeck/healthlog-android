package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.mentalhealth.CreateAssessmentRequest
import dev.healthlog.android.models.mentalhealth.CreateAssessmentResponse
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.stores.WellbeingStoreTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Transferred from HealthLogTests/Repositories/MentalHealthRepositoryTests.swift. */
class MentalHealthRepositoryTests : WellbeingStoreTest() {
    private val repo get() = MentalHealthRepository(world.api, world.outbox)

    private fun row(id: String, instrument: String, total: Int, band: String, flagged: Boolean = false, crisisShownAt: String = "null") =
        """{"id":"$id","instrument":"$instrument","locale":"en","version":"standard","totalScore":$total,"severityBand":"$band","item9Flagged":$flagged,
            "crisisShownAt":$crisisShownAt,"takenAt":"2026-06-28T08:00:00.000Z","createdAt":"2026-06-28T08:00:00.000Z"}"""

    @Test
    fun decodeRow() {
        val dto = hlJson.decodeFromString<MentalHealthAssessmentDTO>(row("mh1", "PHQ9", 18, "modSevere", flagged = true, crisisShownAt = "\"2026-06-28T08:00:00.000Z\""))
        assertEquals("mh1", dto.id)
        assertEquals(MentalHealthInstrument.phq9, dto.instrument)
        assertEquals(18, dto.totalScore)
        assertEquals("modSevere", dto.severityBand)
        assertTrue(dto.item9Flagged)
        assertNotNull(dto.crisisShownAt)
    }

    /** The ninth question decides about the numbers, not the score. */
    @Test
    fun decodeResponseWithCrisis() {
        val response = hlJson.decodeFromString<CreateAssessmentResponse>(
            """{"assessment":${row("mh2", "PHQ9", 3, "minimal", flagged = true)},"actionThreshold":10,"crisis":{"emergencyNumber":"112","resources":[
                {"id":"telefonSeelsorge","contacts":["0800 111 0 111","0800 111 0 222","telefonseelsorge.de"]},{"id":"nummerGegenKummer","contacts":["116 111"]}]}}""",
        )
        assertEquals(10, response.actionThreshold)
        assertTrue(response.assessment.item9Flagged)
        assertEquals("112", response.crisis?.emergencyNumber)
        assertEquals("telefonSeelsorge", response.crisis?.resources?.first()?.id)
        assertEquals(3, response.crisis?.resources?.first()?.contacts?.size)
    }

    @Test
    fun decodeResponseCrisisNull() {
        val response = hlJson.decodeFromString<CreateAssessmentResponse>("""{"assessment":${row("mh3", "GAD7", 8, "mild")},"actionThreshold":10,"crisis":null}""")
        assertFalse(response.assessment.item9Flagged)
        assertNull(response.crisis)
    }

    @Test
    fun historyEnvelope() = onMain {
        server.answer = { Answer.data("""{"assessments":[${row("mh1", "PHQ9", 2, "minimal")}]}""") }
        assertEquals(listOf(MentalHealthInstrument.phq9), repo.history().map { it.instrument })
        assertEquals(listOf("GET /api/mental-health/assessments"), server.asked)
    }

    @Test
    fun decodeSciRow() {
        val dto = hlJson.decodeFromString<MentalHealthAssessmentDTO>(row("sci1", "SCI", 17, "aboveThreshold"))
        assertEquals(dto, hlJson.decodeFromString<MentalHealthAssessmentDTO>(hlJson.encodeToString(MentalHealthAssessmentDTO.serializer(), dto)))
        assertEquals(MentalHealthInstrument.sci to 17, dto.instrument to dto.totalScore)
    }

    @Test
    fun filteredSciHistoryQuery() = onMain {
        server.answer = { Answer.data("""{"assessments":[${row("sci1", "SCI", 21, "aboveThreshold")}]}""") }
        val history = repo.history(instrument = MentalHealthInstrument.sci, limit = 40)
        assertEquals(listOf("sci1"), history.map { it.id })
        val url = server.requests.single().url
        assertEquals(listOf("SCI", "40", "0"), listOf("instrument", "limit", "offset").map(url::queryParameter))
    }

    /** The key is the id in the body: a replay a day later is still the same check-in. */
    @Test
    fun submitRequestShape() = onMain {
        server.answer = { Answer(201, """{"data":{"assessment":${row("mh9", "PHQ9", 6, "mild")},"actionThreshold":10,"crisis":null},"error":null}""") }
        repo.submit(
            CreateAssessmentRequest(
                instrument = MentalHealthInstrument.phq9, items = listOf(1, 1, 1, 0, 1, 0, 1, 0, 1), functionalDifficulty = 2, locale = "en", source = "IOS", externalId = "ext-abc-123",
            ),
        )
        val request = server.requests.single()
        assertEquals("POST /api/mental-health/assessments", server.asked.single())
        assertEquals("ext-abc-123", request.headers["Idempotency-Key"])
        val body = hlJson.parseToJsonElement(checkNotNull(request.body).utf8()).jsonObject
        assertEquals(9, body.getValue("items").jsonArray.size)
        assertEquals(
            mapOf("instrument" to "PHQ9", "functionalDifficulty" to "2", "locale" to "en", "source" to "IOS", "externalId" to "ext-abc-123"),
            (body - "items").mapValues { it.value.jsonPrimitive.content },
        )
    }

    @Test
    fun retriableSubmitEnqueues() = onMain {
        server.answer = { Answer(503, "{}") }
        try {
            repo.submit(CreateAssessmentRequest(instrument = MentalHealthInstrument.phq9, items = List(9) { 0 }, locale = "en"))
            fail("The failure has to be told.")
        } catch (_: HLError) {
            assertEquals(listOf(OutboxKind.createMentalHealthAssessment), world.outbox.snapshot().map { it.kind })
        }
    }
}

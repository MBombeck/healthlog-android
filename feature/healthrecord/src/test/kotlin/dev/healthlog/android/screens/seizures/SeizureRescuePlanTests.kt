package dev.healthlog.android.screens.seizures

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.seizures.SeizureIlaeType
import dev.healthlog.android.models.seizures.SeizureRescueDoseCreate
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.models.seizures.SeizureRescueRoute
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The emergency plan of a seizure type: what a save sends, and which medications the picker offers. */
class SeizureRescuePlanTests : HealthRecordTest() {
    private val stored = SeizureTypeDTO(
        id = "type-1", label = "Der Große", ilaeType = SeizureIlaeType.focalImpaired, rescuePlan = "Nach drei Minuten Buccolam geben.", rescueMedicationId = "med-1",
        rescueMedicationName = "Buccolam", rescueDoseAmount = 7.125, rescueDoseUnit = "mg", rescueRoute = SeizureRescueRoute.buccal,
    )

    private fun medication(id: String, asNeeded: Boolean, tracks: Boolean = true, dose: String = "10 mg"): Medication = hlJson.decodeFromString<MedicationWireDTO>(
        """{"id":"$id","name":"Mittel $id","dose":"$dose","active":true,"notificationsEnabled":false,"schedules":[],"asNeeded":$asNeeded,"trackIntake":$tracks}""",
    ).toDomain()

    private fun body(draft: SeizureRescuePlanDraft, from: SeizureTypeDTO?): JsonObject =
        hlJson.encodeToJsonElement(SeizureTypeWrite.serializer(), draft.apply(SeizureTypeWrite(), from)).jsonObject

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    @Test
    fun `an untouched plan is not sent, whatever digits the dose has`() {
        assertTrue(body(SeizureRescuePlanDraft.of(stored), stored).isEmpty())
        assertTrue(body(SeizureRescuePlanDraft.of(null), null).isEmpty())
    }

    @Test
    fun `a new type sends every field that was filled in`() {
        val draft = SeizureRescuePlanDraft(plan = " Notruf nach fünf Minuten. ", medicationId = "med-2", amount = "10", unit = " mg ", route = SeizureRescueRoute.intranasal)
        val sent = body(draft, null)
        assertEquals("Notruf nach fünf Minuten.", sent.text("rescuePlan"))
        assertEquals("med-2", sent.text("rescueMedicationId"))
        assertEquals(10.0, sent.text("rescueDoseAmount").toDouble(), 0.0)
        assertEquals("mg", sent.text("rescueDoseUnit"))
        assertEquals("INTRANASAL", sent.text("rescueRoute"))
    }

    @Test
    fun `only the changed field travels, an emptied one as null`() {
        assertEquals(mapOf("rescuePlan" to JsonNull, "rescueRoute" to JsonNull), body(SeizureRescuePlanDraft.of(stored).copy(plan = "", route = null), stored).toMap())
    }

    @Test
    fun `taking the medication out clears its dose, unit and route with it`() {
        val draft = SeizureRescuePlanDraft.of(stored).copy(medicationId = null, amount = "keine Zahl")
        assertTrue("a hidden dose does not hold the save back", draft.isValid)
        assertEquals(listOf("rescueMedicationId", "rescueDoseAmount", "rescueDoseUnit", "rescueRoute").associateWith { JsonNull }, body(draft, stored).toMap())
    }

    /** A delegate without the medications reads none. */
    @Test
    fun `a dose without a visible medication stays as it is`() {
        val hidden = SeizureTypeDTO(id = "type-2", label = "x", ilaeType = SeizureIlaeType.focalImpaired, rescueDoseAmount = 5.0, rescueDoseUnit = "mg")
        assertTrue(body(SeizureRescuePlanDraft.of(hidden), hidden).isEmpty())
    }

    @Test
    fun `the amount is a positive number up to the bound of the server, or empty`() {
        for ((text, valid) in listOf("" to true, "5" to true, "0" to false, "-1" to false, "abc" to false, "100001" to false)) {
            assertEquals(text, valid, SeizureRescuePlanDraft.of(stored).copy(amount = text).isValid)
        }
    }

    @Test
    fun `the picker offers tracked medications as needed, and the stored one`() {
        val list = listOf(medication("a", asNeeded = true), medication("b", asNeeded = false), medication("c", asNeeded = true, tracks = false), medication("d", asNeeded = true, dose = ""))
        assertEquals(listOf("Mittel a (10 mg)", "Mittel d"), SeizureRescuePlanDraft.options(list, editing = null).map { it.title })
        val withStored = SeizureRescuePlanDraft.options(list, editing = stored)
        assertEquals(listOf("a", "d", "med-1"), withStored.map { it.id })
        assertEquals("Buccolam", withStored.last().title)
    }

    // RecordFilingTests.swift: a dose given is replaced, not edited.

    /** Keeps doses like the server: by key and body, a removal by id. */
    private class DoseServer {
        val stored = mutableListOf<SeizureRescueDoseDTO>()
        val steps = mutableListOf<String>()
        var losesAnswer = false
        var refusesRemoval = false

        fun add(body: SeizureRescueDoseCreate, key: IdempotencyKey): SeizureRescueDoseDTO {
            val dose = SeizureRescueDoseDTO(id = "${key.raw}-${body.doseAmount}", eventId = "e", medicationName = "C", doseAmount = body.doseAmount, givenAt = body.givenAt)
            if (stored.none { it.id == dose.id }) {
                stored += dose
                steps += "add ${body.doseAmount}"
            }
            if (losesAnswer) throw HLError.Network(HLError.Underlying.Timeout)
            return dose
        }

        fun remove(dose: SeizureRescueDoseDTO): Boolean {
            steps += "remove ${dose.doseAmount}"
            return !refusesRemoval && stored.removeAll { it.id == dose.id }
        }
    }

    @Test
    fun `a rescue dose is never gone while its corrected one is not filed`() = onMain {
        val server = DoseServer()
        val filing = RescueDoseFiling()
        suspend fun save(amount: Double) = filing.save(
            SeizureRescueDoseCreate(medicationName = "C", doseAmount = amount, givenAt = "2026-12-24T09:00:00Z"),
            add = { body, attempt ->
                try {
                    attempt.send(body) { sent, key -> server.add(sent, key) }
                } catch (_: HLError) {
                    null
                }
            },
            remove = server::remove,
        )
        server.losesAnswer = true
        assertFalse(save(0.125))
        server.losesAnswer = false
        server.refusesRemoval = true
        assertFalse("the old dose still stands: the form says so", save(0.25))
        assertEquals(listOf(0.125, 0.25), server.stored.map { it.doseAmount })
        server.refusesRemoval = false
        assertTrue(save(0.25))
        assertEquals(listOf(0.25), server.stored.map { it.doseAmount })
        assertEquals(listOf("add 0.125", "add 0.25", "remove 0.125", "remove 0.125"), server.steps)
    }
}

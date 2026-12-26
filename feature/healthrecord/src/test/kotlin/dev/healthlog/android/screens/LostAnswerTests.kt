package dev.healthlog.android.screens

import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.screens.seizures.SeizureEventSheetState
import dev.healthlog.android.screens.seizures.SeizureRescueDoseSheetState
import dev.healthlog.android.screens.vaccinations.VaccinationDraft
import dev.healthlog.android.screens.vaccinations.VaccinationSheetState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A form is saved, the server files the record and the answer is lost. Then
 * somebody adds a word and saves again. One record has to come of it: the server
 * takes the same key with other words for something new.
 */
class LostAnswerTests : HealthRecordTest() {
    private val world by lazy { HealthRecordWorld() }

    @After
    fun letGo() = world.close()

    /** Every record the server made, by the key and the words it came with. */
    private val made = linkedMapOf<Pair<String?, String>, String>()
    private var losesAnswers = true

    /** A server that repeats its answer for the same key with the same words, and for nothing else. */
    private fun files(posted: String, record: (id: String) -> String) {
        world.handler = handler@{ method, path, body ->
            if (method != "POST" || path != posted) return@handler null
            val key = world.asked.last { it.method == "POST" && it.path == path }.key
            val id = made.getOrPut(key to body) { "new-${made.size + 1}" }
            if (losesAnswers) 503 to "{}" else 201 to """{"data":${record(id)},"error":null}"""
        }
    }

    private fun changes() = world.asked.filter { it.method !in setOf("GET", "POST") }.map { "${it.method} ${it.path}" }

    @Test
    fun `a vaccination is filed once, and what was added goes onto it`() = onMain {
        files("/api/vaccinations") { """{"id":"$it","occurredAt":"2026-11-28T12:00:00.000Z","antigenSlug":"tdap"}""" }
        val state = VaccinationSheetState(world.container, dose = null, VaccinationPermissions.owner)
        state.draft = state.draft.copy(choice = VaccinationDraft.Choice.Catalog("tdap"))
        assertFalse(state.save())
        losesAnswers = false
        state.draft = state.draft.copy(lotNumber = "AB12")
        assertTrue(state.save())
        assertEquals(1, made.size)
        assertEquals(listOf("PATCH /api/vaccinations/new-1"), changes())
        assertTrue("AB12" in world.asked.last { it.method == "PATCH" }.body)
    }

    @Test
    fun `saved again without a change it is one request over and over`() = onMain {
        files("/api/vaccinations") { """{"id":"$it","occurredAt":"2026-11-28T12:00:00.000Z","antigenSlug":"tdap"}""" }
        val state = VaccinationSheetState(world.container, dose = null, VaccinationPermissions.owner)
        state.draft = state.draft.copy(choice = VaccinationDraft.Choice.Catalog("tdap"))
        assertFalse(state.save())
        losesAnswers = false
        assertTrue(state.save())
        assertEquals(1, made.size)
        assertEquals(emptyList<String>(), changes())
    }

    private val seizure = """"typeProfileId":null,"effectiveIlaeType":"UNKNOWN_UNDETERMINED","onsetAt":"2026-11-30T09:00:00.000Z","onsetPrecision":"APPROX","durationSource":"UNKNOWN","count":1,"certainty":"CONFIRMED","sleepState":"UNKNOWN","semiology":[],"triggers":[],"postictal":[],"injuries":[],"emergency":"NONE","loggedBy":"owner","loggedByViewer":true,"rescueDoses":[],"flags":{},"createdAt":"2026-11-30T09:00:00.000Z","updatedAt":"2026-11-30T09:00:00.000Z""""

    @Test
    fun `a seizure is filed once, and what was added goes onto it`() = onMain {
        files("/api/seizures/events") { """{"id":"$it",$seizure}""" }
        val store = world.container.seizuresStore
        store.load()
        val state = SeizureEventSheetState(store, editing = null)
        assertFalse(state.save())
        losesAnswers = false
        state.draft = state.draft.copy(note = "At the table")
        state.save()
        assertEquals(1, made.size)
        assertEquals(listOf("PATCH /api/seizures/events/new-1"), changes())
    }

    /** A given dose cannot be changed in its amount: the first one goes, the one that is meant comes. */
    @Test
    fun `a rescue dose that was put right leaves one dose`() = onMain {
        files("/api/seizures/events/seizure-1/rescue") {
            """{"id":"$it","eventId":"seizure-1","medicationName":"Midazolam","doseAmount":7.5,"doseUnit":"mg","givenAt":"2026-11-29T10:05:00.000Z","effect":"UNKNOWN"}"""
        }
        val store = world.container.seizuresStore
        store.load()
        val state = SeizureRescueDoseSheetState(store, checkNotNull(store.event("seizure-1")))
        assertFalse(state.save())
        losesAnswers = false
        state.draft = state.draft.copy(amount = "10")
        assertTrue(state.save())
        assertEquals(listOf("DELETE /api/seizures/events/seizure-1/rescue/new-1"), changes())
        assertEquals(2, made.size)
        assertTrue(made.keys.last().second, "\"doseAmount\":10" in made.keys.last().second)
    }
}

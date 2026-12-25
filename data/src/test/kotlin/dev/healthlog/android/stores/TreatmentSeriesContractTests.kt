package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.EncounterSeriesRef
import dev.healthlog.android.models.SeriesLinkedCondition
import dev.healthlog.android.models.TreatmentSeriesCapability
import dev.healthlog.android.models.TreatmentSeriesDraft
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.TreatmentSeriesList
import dev.healthlog.android.models.TreatmentSeriesSessions
import dev.healthlog.android.models.TreatmentSeriesStatus
import dev.healthlog.android.models.TreatmentSeriesWrite
import dev.healthlog.android.models.UpcomingEncounters
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Series of treatments as server 1.50 sends them, and a server before it, where none of it may show. */
class TreatmentSeriesContractTests : StoreTest() {
    private val payload = """{"series":[
        {"id":"ser_1","title":"Physio, left knee","kind":"THERAPY","plannedSessions":6,"startsOn":"2026-11-02","validUntil":"2026-12-31","endedOn":null,"status":"ACTIVE",
         "sessions":{"done":3,"booked":1,"cancelled":1,"remaining":3},"firstSessionAt":"2026-11-03T08:00:00.000Z","lastSessionAt":"2026-11-20T08:00:00.000Z","nextSessionAt":"2026-11-27T08:00:00.000Z",
         "prescriber":{"id":"pr_1","name":"Dr. A","specialty":"Orthopaedics","practice":null},"performer":{"id":"pr_2","name":"Practice B","specialty":null,"practice":null},
         "condition":{"id":"ep_1","label":"Left knee","date":"2026-10-30","redacted":false},"note":"Note"},
        {"id":"ser_2","title":null,"kind":"THERAPY","plannedSessions":null,"startsOn":"2026-09-01","validUntil":null,"endedOn":"2026-10-01","status":"COMPLETED",
         "sessions":{"done":8,"booked":0,"cancelled":0,"remaining":null},"prescriber":null,"performer":null,"condition":{"id":"ep_9","label":null,"date":null,"redacted":true},"note":null},
        {"title":"no id"},
        {"id":"ser_3","title":"New","status":"PAUSED","sessions":{"done":0,"booked":0,"cancelled":0,"remaining":4}}]}"""

    private val series get() = hlJson.decodeFromString<TreatmentSeriesList>(payload).series
    private val berlin = Calendar(ZoneId.of("Europe/Berlin"))
    private fun json(body: TreatmentSeriesWrite): JsonObject = hlJson.encodeToJsonElement(TreatmentSeriesWrite.serializer(), body).jsonObject

    @Test
    fun `the list reads every field, and a row it cannot read is left out alone`() {
        val rows = series
        assertEquals(listOf("ser_1", "ser_2", "ser_3"), rows.map { it.id })
        val first = rows[0]
        assertEquals(TreatmentSeriesStatus.Active, first.status)
        assertEquals(TreatmentSeriesSessions(done = 3, booked = 1, cancelled = 1, remaining = 3), first.sessions)
        assertEquals("Dr. A", first.prescriber?.displayName)
        assertEquals(SeriesLinkedCondition(id = "ep_1", label = "Left knee", date = "2026-10-30"), first.condition)
        assertTrue(first.isOpen)
        assertNull(rows[1].title)
        assertNull(rows[1].sessions?.remaining)
        assertTrue(rows[1].condition?.redacted == true && !rows[1].isOpen)
        assertEquals(TreatmentSeriesStatus.Unknown("PAUSED"), rows[2].status)
    }

    @Test
    fun `one series brings its sessions with their numbers`() {
        val one = hlJson.decodeFromString<TreatmentSeriesDTO>(
            """{"id":"ser_1","title":"Physio","status":"ACTIVE","visits":[
            {"id":"a","occurredAt":"2026-11-03T08:00:00Z","status":"DONE","series":{"id":"ser_1","title":"Physio","sessionNumber":1,"plannedSessions":6}},
            {"id":"b","occurredAt":"2026-11-10T08:00:00Z","status":"CANCELLED","series":{"id":"ser_1","title":"Physio","sessionNumber":null,"plannedSessions":6}}]}""",
        )
        assertEquals(listOf(1, null), one.visits.map { it.series?.sessionNumber })
    }

    @Test
    fun `a visit names its series, none, or an older server nothing at all`() {
        val rows = hlJson.decodeFromString<UpcomingEncounters>(
            """{"upcoming":[{"id":"a","occurredAt":"2026-11-27T08:00:00Z","series":{"id":"ser_1","title":"Physio","sessionNumber":3,"plannedSessions":6}},
            {"id":"b","occurredAt":"2026-11-28T08:00:00Z","series":null},{"id":"c","occurredAt":"2026-11-29T08:00:00Z"},{"id":"d","occurredAt":"2026-11-30T08:00:00Z","series":{"title":"broken"}}]}""",
        ).upcoming
        assertEquals(listOf(EncounterSeriesRef(id = "ser_1", title = "Physio", sessionNumber = 3, plannedSessions = 6), null, null, null), rows.map { it.series })
    }

    @Test
    fun `a new series sends the form, without an end as an explicit null`() {
        val today = Instant.parse("2026-11-24T08:00:00Z")
        val draft = TreatmentSeriesDraft.of(today = today, calendar = berlin)
            .copy(title = "  Physio  ", plannedSessions = null, validUntil = Instant.parse("2026-12-24T08:00:00Z"), performerId = "pr_2")
        val body = json(draft.createBody(berlin))
        assertEquals("Physio", body["title"]?.jsonPrimitive?.content)
        assertEquals(JsonNull, body["plannedSessions"])
        assertEquals("2026-11-24" to "2026-12-24", body["startsOn"]?.jsonPrimitive?.content to body["validUntil"]?.jsonPrimitive?.content)
        assertEquals("pr_2", body["performerId"]?.jsonPrimitive?.content)
        assertTrue(listOf("prescriberId", "note", "endedOn").none { it in body })
    }

    @Test
    fun `a change sends only what changed, and clears with null`() {
        val original = series.first()
        val draft = TreatmentSeriesDraft.of(editing = original, calendar = berlin)
        assertEquals(JsonObject(emptyMap()), json(draft.patch(against = original, calendar = berlin)))
        val body = json(draft.copy(plannedSessions = 8, validUntil = null, prescriberId = null).patch(against = original, calendar = berlin))
        assertEquals(mapOf("plannedSessions" to JsonPrimitive(8), "validUntil" to JsonNull, "prescriberId" to JsonNull), body.toMap())
    }

    @Test
    fun `ending sets today, taking it up again clears it`() {
        assertEquals("2026-11-24", json(TreatmentSeriesDraft.endBody(ended = true, today = Instant.parse("2026-11-24T08:00:00Z"), calendar = berlin))["endedOn"]?.jsonPrimitive?.content)
        assertEquals(mapOf("endedOn" to JsonNull), json(TreatmentSeriesDraft.endBody(ended = false)).toMap())
    }

    @Test
    fun `never asked is no, 200 opens, 404 closes, everything else says nothing`() {
        val defaults = InMemoryUserDefaults()
        assertFalse(TreatmentSeriesCapability.isAvailable(defaults))
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.available, defaults)
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.of(HLError.Offline), defaults)
        assertTrue(TreatmentSeriesCapability.isAvailable(defaults))
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.of(HLError.Server(404, null, "Not Found")), defaults)
        assertFalse(TreatmentSeriesCapability.isAvailable(defaults))
        assertEquals(TreatmentSeriesCapability.Probe.inconclusive, TreatmentSeriesCapability.Probe.of(HLError.Server(403, null, "x")))
    }

    @Test
    fun `another version of the server forgets what the one before said`() {
        val defaults = InMemoryUserDefaults()
        TreatmentSeriesCapability.noteServerVersion("1.49.0", defaults)
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.absent, defaults)
        TreatmentSeriesCapability.noteServerVersion("1.49.0", defaults)
        assertEquals("0", defaults.string(forKey = TreatmentSeriesCapability.defaultsKey))
        TreatmentSeriesCapability.noteServerVersion("1.50.0", defaults)
        assertNull(defaults.string(forKey = TreatmentSeriesCapability.defaultsKey))
    }

    @Test
    fun `reading the list is the question, and the section hides on a 404 only`() = onMain {
        val defaults = InMemoryUserDefaults()
        val model = TreatmentSeriesListModel(TreatmentSeriesRepository(world.api, defaults))
        server.answer = { Answer.data(payload) }
        assertTrue(model.load())
        val held = model.phase
        assertEquals(3, (held as TreatmentSeriesListModel.Phase.Loaded).series.size)
        assertTrue(TreatmentSeriesCapability.isAvailable(defaults))
        server.answer = { Answer(500) }
        model.load()
        assertEquals("a server that is down takes nothing off the page", held, model.phase)
        server.answer = { Answer(404) }
        model.load()
        assertEquals(TreatmentSeriesListModel.Phase.Hidden, model.phase)
        assertFalse(TreatmentSeriesCapability.isAvailable(defaults))
    }
}

package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An entry set aside because its first send may have landed goes out only when the person says so, and what they wrote on it meanwhile goes with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxSetAsideTests {
    @get:Rule
    val server = TestServer()

    private enum class Entry(val route: String) { reading("/api/measurements"), mood("/api/mood-entries") }

    private val start: Instant = Instant.parse("2026-12-22T08:00:00Z")
    private var clock = start
    private val told = mutableListOf<OutboxDiscardNotice>()
    private lateinit var world: World
    private lateinit var replay: OutboxReplayService

    /** One instant is taken once, as on the server. */
    private var isTaken = false

    @Before
    fun prepare() = HLClock.hold(start, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private suspend fun begin() {
        clock = start
        told.clear()
        isTaken = false
        world = World(server)
        // This server refuses a second dose by itself, so nothing is read first.
        val knowing = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.bulkAlreadyTaken), it) }
        replay = OutboxReplayService(
            outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox, capabilityDefaults = knowing), currentUserProvider = { "hermetic-user" },
            clock = { clock }, pause = {}, measurementsRepo = MeasurementsRepository(world.api, outbox = world.outbox),
            moodRepo = MoodRepository(world.api, world.outbox), labsRepo = LabsRepository(world.api, world.outbox),
        )
        replay.attachDiscardSink { told += it }
        server.requests.clear()
        answers()
    }

    private fun answers() {
        server.answer = { request ->
            when {
                request.method == "DELETE" -> Answer(204)
                "mood" in request.url.encodedPath && request.method == "POST" && isTaken -> Answer.refusal(409, "mood.duplicate_timestamp")
                request.method == "POST" && isTaken -> Answer.refusal(409, "measurement.duplicate_timestamp")
                "mood" in request.url.encodedPath -> Answer.data(MOOD).also { isTaken = true }
                else -> Answer.data(READING).also { isTaken = true }
            }
        }
    }

    private val marker = "${OutboxReplayService.unconfirmedPrefix}${start.epochSecond}"

    private suspend fun queue(entry: Entry, id: String = "local-1", value: Double = 82.0, minute: Long = 0): UUID {
        val payload = when (entry) {
            Entry.reading -> OutboxQueue.Payloads.encode(
                Measurement(id = id, kind = MetricKind.weight, recordedAt = start, value = MeasurementValue.Scalar(value), source = MeasurementSource.manual),
            )
            Entry.mood -> OutboxQueue.Payloads.encode(MoodEntry(id = id, recordedAt = start, score = 2))
        }
        val op = OutboxQueue.Operation(
            kind = if (entry == Entry.reading) OutboxKind.createMeasurement else OutboxKind.logMood, payload = payload,
            createdAt = start.plusSeconds(minute * 60), clientEntityId = id, lastError = marker,
        )
        world.outbox.enqueue(op)
        return op.id
    }

    private suspend fun correct(entry: Entry): UUID {
        val payload = when (entry) {
            Entry.reading -> OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.UpdateMeasurement("local-1", MeasurementPatch.of(value = 72.0), MetricKind.weight))
            Entry.mood -> OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateMood("local-1", MoodEntryPatch(note = "better")))
        }
        val op = OutboxQueue.Operation(
            kind = if (entry == Entry.reading) OutboxKind.updateMeasurement else OutboxKind.updateMood, payload = payload,
            createdAt = start.plusSeconds(60), clientEntityId = "local-1",
        )
        world.outbox.enqueue(op)
        return op.id
    }

    private suspend fun passes(count: Int = 2) = repeat(count) { replay.runOnce() }

    private fun values() = server.requests.filter { it.method != "GET" }
        .mapNotNull { Json.parseToJsonElement(it.body?.utf8().orEmpty()).jsonObject["value"]?.jsonPrimitive?.content?.toDouble()?.toInt() }

    private fun forEach(body: suspend (Entry) -> Unit) = runBlocking {
        for (entry in Entry.entries) {
            begin()
            body(entry)
        }
    }

    @Test
    fun `an entry without an answer for days stays until the person sends it`() = forEach { entry ->
        queue(entry)
        clock = start.plusSeconds(48 * 3600)
        passes(3)
        assertEquals("$entry", emptyList<String>(), server.asked)
        assertEquals("$entry", listOf(OutboxHeldGroup(OutboxHoldReason.UnconfirmedTooLong, 1)), world.outbox.heldGroups())
        assertEquals("$entry", 1, world.outbox.rearmHeld())
        passes()
        assertEquals("$entry", listOf("POST ${entry.route}"), server.asked)
        assertEquals("$entry", emptyList<OutboxHeldGroup>(), world.outbox.heldGroups())
    }

    @Test
    fun `a correction goes out right behind its entry, never without it`() = forEach { entry ->
        val create = queue(entry)
        val edit = correct(entry)
        world.outbox.markDeadLetter(create, lastError = marker)
        world.outbox.markDeadLetter(edit, lastError = "404")
        clock = start.plusSeconds(48 * 3600)
        passes()
        assertEquals("$entry", emptyList<String>(), server.asked)
        world.outbox.rearmHeld()
        passes()
        assertEquals("$entry", listOf("POST ${entry.route}", "PUT ${entry.route}/srv-1"), server.asked)
        assertEquals("$entry", 0, world.outbox.pendingCount() + world.outbox.deadLetterCount())
        if (entry == Entry.reading) assertEquals(listOf(82, 72), values())
    }

    @Test
    fun `of two entries for one instant the later one reaches the server, the other is told`() = forEach { entry ->
        for ((index, value) in listOf(82.0, 72.0).withIndex()) {
            world.outbox.markDeadLetter(queue(entry, id = "local-$index", value = value, minute = index.toLong()), lastError = marker)
        }
        clock = start.plusSeconds(48 * 3600)
        assertEquals("$entry", 2, world.outbox.rearmHeld())
        passes()
        assertEquals("$entry", 2, server.asked.size)
        if (entry == Entry.reading) assertEquals("the last word first", 72, values().first())
        assertEquals("$entry", listOf(OutboxDiscardNotice.Reason.serverRejected), told.map { it.reason })
        assertEquals("$entry", 0, world.outbox.pendingCount())
    }

    @Test
    fun `a later entry that cannot be sent yet keeps the earlier one of its instant back`() = runBlocking {
        begin()
        queue(Entry.reading, id = "local-0", value = 82.0)
        queue(Entry.reading, id = "local-1", value = 72.0, minute = 1)
        server.answer = { Answer(503) }
        passes(1)
        assertEquals("the earlier one was not tried", setOf(72), values().toSet())
        server.requests.clear()
        answers()
        clock = start.plusSeconds(60)
        passes(1)
        assertEquals(72, values().first())
    }

    @Test
    fun `a delete of an entry set aside is found and goes with it`() = runBlocking {
        for (undone in listOf(false, true)) {
            begin()
            world.outbox.markDeadLetter(queue(Entry.reading), lastError = marker)
            val readings = MeasurementsRepository(world.api, outbox = world.outbox)
            readings.delete("local-1")
            clock = start.plusSeconds(3600)
            passes()
            assertEquals(emptyList<String>(), server.asked)
            assertEquals("the delete does not wait alone", 0, world.outbox.pendingCount())
            if (undone) assertEquals(PendingWithdrawal.Withdrawn(mayHaveLanded = false), readings.withdrawQueuedDelete(listOf("local-1")))
            world.outbox.rearmHeld()
            passes()
            assertEquals(listOf("POST /api/measurements") + if (undone) emptyList() else listOf("DELETE /api/measurements/srv-1"), server.asked)
            assertEquals(0, world.outbox.deadLetterCount())
        }
    }

    @Test
    fun `a dose goes out at any age, the server books a slot once`() = runBlocking {
        begin()
        val entry = MedicationsRepository.BulkIntakeEntry(medicationId = "med-1", scheduledFor = start, takenAt = start, skipped = false, idempotencyKey = "k-1")
        world.outbox.enqueue(
            OutboxQueue.Operation(
                kind = OutboxKind.takeMedication, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.ReminderIntake(entry)),
                idempotencyKey = "k-1", createdAt = start, lastError = marker,
            ),
        )
        server.answer = { request ->
            when {
                request.method == "GET" && request.url.encodedPath.endsWith("/dose-history") ->
                    Answer.data("""{"from":"2026-12-22T00:00:00Z","to":"2026-12-23T00:00:00Z","rows":[]}""")
                request.method == "GET" ->
                    Answer.data("""{"events":[],"meta":{"total":0,"limit":50,"offset":0,"hasMore":false}}""")
                else ->
                    Answer.data("""{"entries":[{"index":0,"status":"inserted","id":"i-1"}]}""")
            }
        }
        clock = start.plusSeconds(72 * 3600)
        passes(1)
        assertEquals(listOf("GET /api/medications/med-1/intake", "GET /api/medications/med-1/dose-history", "POST /api/medications/intake/bulk"), server.asked)
        assertEquals(0, world.outbox.pendingCount() + world.outbox.deadLetterCount())
        assertTrue(told.isEmpty())
    }

    /** The marker was made without a connection as well: its id stands in the payload, not in the column. */
    @Test
    fun `a lab reading of a marker the server does not know waits for the marker`() = runBlocking {
        begin()
        val labs = LabsRepository(world.api, world.outbox)
        val marker = OutboxQueue.makeProvisionalEntityID()
        val error = runCatching { labs.createLab(LabResultCreate(biomarkerId = marker, value = 5.4, takenAt = "2026-12-22"), clientEntityId = OutboxQueue.makeProvisionalEntityID()) }
            .exceptionOrNull()
        assertTrue("$error", (error as HLError).shouldPersistToOutbox)
        assertEquals("never sent with that id", emptyList<String>(), server.asked)
        world.outbox.applyEntityRemap(from = marker, to = "bio-1")
        server.answer = { Answer(503) }
        passes(1)
        assertEquals("bio-1", Json.parseToJsonElement(server.requests.first().body!!.utf8()).jsonObject["biomarkerId"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a change made on an entry that has just landed goes to the server's id`() = runBlocking {
        begin()
        var asked = 0
        world.outbox.onTurnWaiting = { asked += 1 }
        world.outbox.applyEntityRemap(from = "optimistic-1", to = "srv-1")
        runCatching { AllergiesRepository(world.api, world.outbox).update("optimistic-1", AllergyPatch(note = RecordPatchField.Clear)) }
        assertTrue("a pass is asked for", asked > 0)
        assertEquals("srv-1", world.outbox.snapshot().single().clientEntityId)
        assertTrue("\"srv-1\"" in world.outbox.snapshot().single().payload.utf8())
    }

    private companion object {
        const val MOOD = """{"id":"srv-1","mood":"GUT","tags":[],"moodLoggedAt":"2026-12-22T08:00:00Z","source":"MANUAL"}"""
        const val READING = """{"id":"srv-1","type":"WEIGHT","value":72.0,"measuredAt":"2026-12-22T08:00:00Z"}"""
    }
}

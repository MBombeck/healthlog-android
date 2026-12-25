package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.environment
import dev.healthlog.android.keychain
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.APIRetryClock
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.flow.MutableStateFlow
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

/** A write that found no server was never sent: it waits, at any age, and arrives in the order it was made. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NoConnectionWriteTests {
    @get:Rule
    val server = TestServer()

    private val start: Instant = Instant.parse("2026-12-22T08:00:00Z")
    private var clock = start

    @Before
    fun holdTheMoment() = HLClock.hold(start, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private suspend fun failure(api: APIClient, request: APIRequest<EmptyResponse>): HLError? = try {
        api.send(request)
        null
    } catch (error: HLError) {
        error
    }

    private val write get() = APIRequest.post<EmptyResponse, _>("/api/allergies", mapOf("substance" to "Penicillin"))

    @Test
    fun `a closed port is no connection for a write, and a read keeps its own words`() = runBlocking {
        val world = World(server)
        server.stop()
        assertEquals(HLError.Offline, failure(world.api, write))
        assertEquals("one try, not four", emptyList<Double>(), world.waits.toList())
        assertTrue(failure(world.api, APIRequest.get<EmptyResponse>("/api/allergies")) is HLError.Network)
    }

    @Test
    fun `an answer that was lost once may still have landed`() = runBlocking {
        val world = World(server)
        server.answer = { Answer(503) }
        val told = failure(world.api, write)
        assertTrue("$told", told is HLError.Server)
        assertTrue(server.requests.size > 1)
    }

    /** Without a network a form does not stand for a minute: five seconds, then the entry waits in the queue. */
    @Test
    fun `a write with a body waits a short while for a network, a read as long as it takes`() = runBlocking {
        val online = MutableStateFlow(false)
        val api = APIClient(
            environment = environment(server), keychain = keychain(server, true), isOnline = online,
            retryClock = APIRetryClock(now = { HLClock.now() }, sleep = {}),
        )
        val waited = measureTime { assertEquals(HLError.Offline, failure(api, write)) }
        assertTrue("$waited", waited in 4.seconds..15.seconds)
        assertEquals(emptyList<String>(), server.asked)
    }

    // MARK: - After days

    private val world by lazy { World(server) }

    private fun replay() = OutboxReplayService(
        outbox = world.outbox,
        medicationsRepo = MedicationsRepository(world.api, world.outbox),
        currentUserProvider = { world.keychain.getString(KeychainKey.userID) },
        clock = { clock },
        pause = {},
        measurementsRepo = MeasurementsRepository(world.api, outbox = world.outbox),
        moodRepo = MoodRepository(world.api, world.outbox),
    )

    private val marker = "${OutboxReplayService.unconfirmedPrefix}${start.epochSecond}"
    private val reading = Measurement(id = "local-1", kind = MetricKind.weight, recordedAt = start, value = MeasurementValue.Scalar(82.5), source = MeasurementSource.manual)

    private suspend fun queue(kind: OutboxKind, payload: okio.ByteString, key: String, at: Instant = start, lastError: String? = null) = world.outbox.enqueue(
        OutboxQueue.Operation(kind = kind, payload = payload, idempotencyKey = key, createdAt = at, clientEntityId = "local-1", lastError = lastError),
    )

    private fun stored(mood: Boolean) = if (mood) {
        """{"id":"srv-1","mood":"GUT","tags":[],"moodLoggedAt":"2026-12-22T08:00:00Z","source":"MANUAL"}"""
    } else {
        """{"id":"srv-1","type":"WEIGHT","value":72.5,"measuredAt":"2026-12-22T08:00:00Z"}"""
    }

    @Test
    fun `an entry and its change that waited for days arrive in order`() {
        for (mood in listOf(false, true)) for (deletes in listOf(false, true)) runBlocking {
            for (op in world.outbox.snapshot()) world.outbox.remove(op.id)
            clock = start
            val payloads = OutboxQueue.Payloads
            val (entry, change) = if (mood) OutboxKind.logMood to (if (deletes) OutboxKind.deleteMood else OutboxKind.updateMood) else
                OutboxKind.createMeasurement to (if (deletes) OutboxKind.deleteMeasurement else OutboxKind.updateMeasurement)
            queue(entry, if (mood) payloads.encode(MoodEntry(id = "local-1", recordedAt = start, score = 2)) else payloads.encode(reading), "k-create")
            val changed = when {
                mood && deletes -> payloads.encode(OutboxQueue.Payloads.DeleteMood("local-1"))
                mood -> payloads.encode(OutboxQueue.Payloads.UpdateMood("local-1", MoodEntryPatch(note = "better")))
                deletes -> payloads.encode(MeasurementOutboxPayloads.DeleteMeasurement("local-1"))
                else -> payloads.encode(MeasurementOutboxPayloads.UpdateMeasurement("local-1", MeasurementPatch.of(value = 72.5), MetricKind.weight))
            }
            queue(change, changed, "k-change", at = start.plusSeconds(60))
            clock = start.plusSeconds(48 * 3600)
            server.requests.clear()
            server.answer = { Answer(503) }
            val service = replay()
            service.runOnce()
            assertTrue("the change waits while its entry does", server.requests.isNotEmpty() && server.requests.all { it.method == "POST" })
            assertEquals(listOf("k-create", "k-change"), world.outbox.snapshot().map { it.idempotencyKey })
            server.requests.clear()
            server.answer = { if (it.method == "DELETE") Answer(204) else Answer.data(stored(mood)) }
            clock = clock.plusSeconds(3600)
            service.runOnce()
            val route = if (mood) "/api/mood-entries" else "/api/measurements"
            assertEquals(listOf("POST $route", "${if (deletes) "DELETE" else "PUT"} $route/srv-1"), server.asked)
            assertEquals("k-create", server.requests.first().headers["Idempotency-Key"])
            assertEquals(0, world.outbox.pendingCount())
            assertEquals(0, world.outbox.deadLetterCount())
        }
    }

    @Test
    fun `a reading that waited for days goes out once, and one the server has is not asked about again`() = runBlocking {
        queue(OutboxKind.createMeasurement, OutboxQueue.Payloads.encode(reading), "k-create")
        server.answer = { Answer.refusal(409, "measurement.duplicate_timestamp") }
        clock = start.plusSeconds(48 * 3600)
        val service = replay()
        service.runOnce()
        service.runOnce()
        assertEquals(listOf("POST /api/measurements"), server.asked)
        assertEquals(0, world.outbox.pendingCount())
    }

    // MARK: - Blood pressure

    /** "PUT /api/measurements/srv-dia 80" */
    private fun writes() = server.requests.filter { it.method != "GET" }.map {
        val value = Json.parseToJsonElement(it.body?.utf8().orEmpty()).jsonObject["value"]?.jsonPrimitive?.content?.toDouble()?.toInt()
        "${it.method} ${it.url.encodedPath} $value"
    }

    private fun pressureServer(takesEdits: Boolean) {
        server.requests.clear()
        server.answer = { request ->
            val body = Json.parseToJsonElement(request.body?.utf8().orEmpty().ifEmpty { "{}" }).jsonObject
            val isDiastolic = request.url.encodedPath.endsWith("srv-dia") || body["type"]?.jsonPrimitive?.content == "BLOOD_PRESSURE_DIA"
            val row = if (isDiastolic) """"id":"srv-dia","type":"BLOOD_PRESSURE_DIA"""" else """"id":"srv-sys","type":"BLOOD_PRESSURE_SYS""""
            if (request.method == "PUT" && !takesEdits) Answer(503) else Answer.data("""{$row,"value":${body["value"]},"measuredAt":"2026-12-22T08:00:00Z"}""")
        }
    }

    @Test
    fun `a blood pressure corrected offline arrives with both corrected values, also after a restart in between`() {
        for (later in listOf(false, true)) runBlocking {
            for (op in world.outbox.snapshot()) world.outbox.remove(op.id)
            // The service of the round before would answer the call.
            world.outbox.onTurnWaiting = null
            clock = start
            val pressure = reading.copy(kind = MetricKind.bloodPressure, value = MeasurementValue.BloodPressure(systolic = 140.0, diastolic = 90.0))
            queue(OutboxKind.createMeasurement, OutboxQueue.Payloads.encode(pressure), "k-create", lastError = marker)
            val repo = MeasurementsRepository(world.api, outbox = world.outbox)
            try {
                repo.update("local-1", MeasurementPatch.of(value = 140.0, measuredAt = start, diastolic = 80.0), MetricKind.bloodPressure)
            } catch (waits: HLError) {
                assertTrue("it waits behind its entry", waits.shouldPersistToOutbox)
            }
            val corrected = listOf("PUT /api/measurements/srv-sys 140", "PUT /api/measurements/srv-dia 80")
            pressureServer(takesEdits = !later)
            clock = start.plusSeconds(3600)
            replay().runOnce()
            assertEquals(listOf("POST /api/measurements 140", "POST /api/measurements 90"), writes().take(2))
            if (later) {
                pressureServer(takesEdits = true)
                clock = clock.plusSeconds(3600)
                replay().runOnce()
                assertEquals(corrected, writes())
            } else {
                assertEquals(corrected, writes().drop(2))
            }
            assertEquals(0, world.outbox.pendingCount())
            assertEquals(0, world.outbox.deadLetterCount())
        }
    }

    @Test
    fun `a correction of a blood pressure without its second row is set aside and never half sent`() = runBlocking {
        val body = MeasurementOutboxPayloads.UpdateMeasurement("local-1", MeasurementPatch.of(value = 140.0), MetricKind.bloodPressure, diastolicValue = 80.0)
        world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.updateMeasurement, payload = OutboxQueue.Payloads.encode(body), clientEntityId = "srv-sys"))
        pressureServer(takesEdits = true)
        replay().runOnce()
        assertEquals(emptyList<String>(), writes())
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(1, world.outbox.deadLetterCount())
    }
}

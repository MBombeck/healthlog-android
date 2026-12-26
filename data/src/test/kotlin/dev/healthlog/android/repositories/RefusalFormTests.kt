package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A 403, 404 or 410 is a refusal when HealthLog gave it, and that shows in its form: `data` is there and null, `error` is
 * a text. The code came with 1.43.7 and says nothing about it. Anything else is a proxy's, and counts as a 5xx, a 401 too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RefusalFormTests {
    @get:Rule
    val server = TestServer()

    private val world by lazy { World(server) }
    private val start: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")
    private var now = start

    private val statuses = listOf(403, 404, 410)
    private val ours = listOf(
        """{"data":null,"error":"No","meta":{"errorCode":"http.refused"}}""",
        """{"data":null,"error":"No"}""",
        """{"data":null,"error":"No","meta":{"demo":true}}""",
    )
    private val foreign = listOf(
        "<html><body>404 page not found</body></html>", "", "Forbidden", """{"error":"No"}""", """{"error":"No","meta":{"errorCode":"http.refused"}}""",
        """{"data":null}""", """{"data":null,"error":null}""", """{"data":null,"error":{"code":404}}""", """{"data":{},"error":"No"}""", """["No"]""",
    )

    @Before
    fun holdTheMoment() = HLClock.hold(start, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private fun each(bodies: List<String>, check: suspend (Answer) -> Unit) = runBlocking {
        for (status in if (bodies === foreign) statuses + 401 else statuses) for (body in bodies) check(Answer(status, body))
    }

    // MARK: - Reading

    private suspend fun readRefused(answer: Answer): Boolean {
        server.answer = { answer }
        return try {
            world.api.send(APIRequest.get<EmptyResponse>("/api/medications"))
            error("no error after $answer")
        } catch (error: HLError) {
            error.deniesData
        }
    }

    @Test
    fun `reading, only a refusal of HealthLog takes away what is stored`() {
        each(ours) { assertEquals("$it", true, readRefused(it)) }
        each(foreign) { assertEquals("$it", false, readRefused(it)) }
    }

    // MARK: - Writing

    private val medications by lazy {
        MedicationsRepository(
            world.api, world.outbox,
            capabilityDefaults = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.bulkAlreadyTaken), it) },
        )
    }
    private val measurements by lazy { MeasurementsRepository(world.api, outbox = world.outbox) }
    private val moods by lazy { MoodRepository(world.api, world.outbox) }
    private val replay by lazy {
        OutboxReplayService(
            outbox = world.outbox, medicationsRepo = medications, currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {},
            measurementsRepo = measurements, moodRepo = moods,
        )
    }

    private class Write(val route: String, val saved: String, val send: suspend () -> Unit)

    private val reading = Measurement(id = "local-1", kind = MetricKind.weight, recordedAt = start, value = MeasurementValue.Scalar(82.5), source = MeasurementSource.manual)

    private val writes by lazy {
        listOf(
            Write("POST /api/medications/intake/bulk", """{"entries":[{"index":0,"status":"updated","id":"intake-1","slotInstant":"2026-12-23T06:00:00.000Z"}]}""") {
                medications.recordFromReminder("med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = start)
            },
            Write("POST /api/measurements", """{"id":"srv-1","type":"WEIGHT","value":82.5,"measuredAt":"2026-12-23T08:00:00Z"}""") { measurements.create(reading) },
            Write("POST /api/mood-entries", """{"id":"srv-1","mood":"GUT","tags":[],"moodLoggedAt":"2026-12-23T08:00:00Z","source":"MANUAL"}""") {
                moods.logDurable(score = 4, tags = emptyList(), note = null)
            },
        )
    }

    private suspend fun empty() {
        for (op in world.outbox.snapshot()) world.outbox.remove(op.id)
        now = start
        server.requests.clear()
    }

    private suspend fun sendNow(write: Write, answer: Answer) {
        empty()
        server.answer = { answer }
        try {
            write.send()
        } catch (_: HLError) {
            // Whether it waits stands in the queue.
        }
    }

    private suspend fun pass() {
        now = now.plusSeconds(3600)
        replay.runOnce()
    }

    @Test
    fun `an entry a proxy turned away waits and arrives once, under its own key`() {
        for (write in writes) each(foreign) { answer ->
            val what = "${write.route} $answer"
            sendNow(write, answer)
            assertEquals(what, 1, world.outbox.pendingCount())
            pass()
            assertEquals("$what, again", 1, world.outbox.pendingCount())
            server.answer = { Answer.data(write.saved) }
            pass()
            assertEquals(what, List(3) { write.route }, server.asked)
            assertEquals("$what: one key", 1, server.requests.map { checkNotNull(it.headers["Idempotency-Key"]) }.toSet().size)
            assertEquals(what, 0, world.outbox.pendingCount())
            assertEquals(what, 0, world.outbox.deadLetterCount())
        }
    }

    @Test
    fun `an entry HealthLog refuses does not wait`() {
        for (write in writes) each(ours) { answer ->
            sendNow(write, answer)
            assertEquals("${write.route} $answer", 0, world.outbox.pendingCount())
            assertEquals("${write.route} $answer", listOf(write.route), server.asked)
        }
    }

    @Test
    fun `a waiting entry HealthLog refuses is set aside, kept and never sent again`() = runBlocking {
        for (write in writes) {
            val before = world.outbox.deadLetterCount()
            sendNow(write, Answer(503))
            server.requests.clear()
            server.answer = { Answer(403, ours[1]) }
            pass()
            pass()
            assertEquals(write.route, listOf(write.route), server.asked)
            assertEquals(write.route, 0, world.outbox.pendingCount())
            assertEquals(write.route, before + 1, world.outbox.deadLetterCount())
        }
    }

    // MARK: - Deleting

    private suspend fun isStillWaiting(answer: Answer): Boolean {
        empty()
        val payload = OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.DeleteMeasurement("srv-1"))
        world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.deleteMeasurement, payload = payload))
        server.answer = { answer }
        pass()
        assertEquals("DELETE /api/measurements/srv-1", server.asked.distinct().single())
        return world.outbox.pendingCount() == 1
    }

    @Test
    fun `a deletion is done when HealthLog says gone, and waits when a proxy does`() {
        each(ours) { assertEquals("$it", false, isStillWaiting(it)) }
        each(foreign) { assertEquals("$it", true, isStillWaiting(it)) }
    }
}

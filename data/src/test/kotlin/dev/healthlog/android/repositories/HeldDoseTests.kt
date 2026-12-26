package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A dose that waits is never given up for what a proxy or a broken server says, never hidden, and never booked twice.
 * One that an earlier version of the app held back for good goes out as well.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HeldDoseTests {
    @get:Rule
    val server = TestServer()

    private val berlin = ZoneId.of("Europe/Berlin")
    private val slot: Instant = Instant.parse("2026-12-23T07:00:00Z")
    private val taken: Instant = Instant.parse("2026-12-23T07:10:00Z")
    private val key = IdempotencyKey(raw = "00000000-0000-4000-8000-000000000001")
    private val proxy = Answer(404, "<html>404 page not found</html>")
    private var now: Instant = taken
        set(value) {
            field = value
            HLClock.hold(value, berlin)
        }
    private val doses = DoseServer(slots = listOf(slot), now = { now })
    private val told = CopyOnWriteArrayList<MedicationAlreadyTaken>()
    private val world by lazy { World(server) }
    private val repo by lazy {
        MedicationsRepository(
            world.api, world.outbox,
            capabilityDefaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), it) },
        )
    }
    private val replay by lazy {
        OutboxReplayService(
            outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {},
            measurementsRepo = MeasurementsRepository(world.api, outbox = world.outbox),
        ).also { service -> service.setAlreadyTakenNotifier { told += it } }
    }

    @Before
    fun begin() {
        now = taken
    }

    @After
    fun letGo() = HLClock.release()

    private fun comeBack() {
        server.requests.clear()
        server.answer = { request ->
            val url = request.url
            val query = url.queryParameterNames.associateWith { url.queryParameter(it) }
            doses.answer(request.method, url.encodedPath, query, request.body?.utf8().orEmpty())?.let { Answer(it.status, it.body) } ?: Answer.data("[]")
        }
    }

    private suspend fun takeWithoutTheServer(answer: Answer = proxy, extra: Boolean = false) {
        server.answer = { answer }
        try {
            if (extra) {
                repo.logIntakeReturningSlot("med-1", scheduledFor = null, takenAt = taken, skipped = false, extraDose = true, idempotencyKey = key)
            } else {
                repo.recordFromReminder("med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = taken, idempotencyKey = key)
            }
        } catch (error: HLError) {
            check(error.shouldPersistToOutbox) { "$error" }
        }
    }

    private suspend fun passes(count: Int) = repeat(count) {
        now = now.plusSeconds(3600)
        replay.runOnce()
    }

    /** As the version before left it: eight attempts, and none ever again. */
    private suspend fun heldByTheVersionBefore() {
        val id = world.outbox.snapshot().single().id
        repeat(8) { world.outbox.incrementAttempts(id, lastError = "HTTP 404") }
        now = now.plusSeconds(3600)
    }

    private val waiting get() = runBlocking { world.outbox.waitingCount(world.outbox.snapshot()) }
    private val sent get() = server.requests.filter { it.method == "POST" }.map { it.headers["Idempotency-Key"] }

    @Test
    fun `a dose twelve rounds of a proxy turned away arrives exactly once`() = runBlocking {
        for (answer in listOf(proxy, Answer(403, "Forbidden"), Answer(422, "<html>no</html>"), Answer(503))) {
            takeWithoutTheServer(answer)
            passes(12)
            assertEquals("$answer: it waits, and that shows", 1, waiting)
            assertEquals("$answer", 0, world.outbox.snapshot().single().attempts)
            comeBack()
            passes(2)
            assertEquals("$answer: once, under its own key", listOf<String?>(key.raw), sent)
            assertEquals("$answer", listOf(taken), doses.live.mapNotNull { it.takenAt })
            assertEquals("$answer", 0, waiting)
            doses.live.forEach { doses.deletedElsewhere(it.id) }
            doses.rows.clear()
        }
    }

    @Test
    fun `no round follows the one before at once`() = runBlocking {
        takeWithoutTheServer()
        passes(1)
        server.requests.clear()
        repeat(5) { replay.runOnce() }
        assertEquals(emptyList<String>(), server.asked)
        heldByTheVersionBefore()
        replay.runOnce()
        server.requests.clear()
        now = now.plusSeconds(14 * 60)
        replay.runOnce()
        assertEquals("one that was held waits longer", emptyList<String>(), server.asked)
        now = now.plusSeconds(120)
        replay.runOnce()
        assertTrue(server.asked.isNotEmpty())
    }

    @Test
    fun `a dose that was held and never entered again goes out with its own key and time`() = runBlocking {
        takeWithoutTheServer()
        heldByTheVersionBefore()
        assertEquals("held, and still waiting", 1, waiting)
        comeBack()
        replay.runOnce()
        assertEquals(listOf<String?>(key.raw), sent)
        assertEquals(taken, doses.at(slot)?.takenAt)
        assertEquals(1, doses.live.size)
        assertEquals(0, waiting)
    }

    @Test
    fun `one that was entered on its slot meanwhile is closed and not sent`() = runBlocking {
        takeWithoutTheServer()
        heldByTheVersionBefore()
        val byHand = taken.plusSeconds(25 * 60)
        doses.takenElsewhere(slot, at = byHand)
        comeBack()
        replay.runOnce()
        assertEquals("nothing is sent", emptyList<String?>(), sent)
        assertEquals(listOf(byHand), doses.live.mapNotNull { it.takenAt })
        assertEquals(0, waiting)
        assertEquals("not given up either", 0, world.outbox.deadLetterCount())
        assertEquals("the person hears of it", listOf(byHand), told.map { it.takenAt })
    }

    @Test
    fun `one that may have been entered as an extra dose is neither sent nor dropped`() = runBlocking {
        takeWithoutTheServer()
        heldByTheVersionBefore()
        val byHand = taken.plusSeconds(5 * 3600)
        doses.takenBeside(byHand)
        comeBack()
        passes(12 * 24)
        assertEquals("nothing is sent", emptyList<String?>(), sent)
        assertEquals("it shows as waiting", 1, waiting)
        assertEquals(0, world.outbox.deadLetterCount())
        // Whoever deletes that entry has answered the question.
        doses.deletedElsewhere(doses.live.single { it.takenAt == byHand }.id)
        passes(1)
        assertEquals(listOf<String?>(key.raw), sent)
        assertEquals(listOf(taken), doses.live.mapNotNull { it.takenAt })
    }

    @Test
    fun `an extra dose that was held is told from one entered at about the same time`() = runBlocking {
        takeWithoutTheServer(extra = true)
        heldByTheVersionBefore()
        doses.takenBeside(taken.plusSeconds(20 * 60))
        comeBack()
        replay.runOnce()
        assertEquals(emptyList<String?>(), sent)
        assertEquals(1, waiting)
        doses.changedElsewhere(doses.live.single { it.takenAt != null }.id, takenAt = taken.plusSeconds(3 * 3600))
        passes(1)
        assertEquals(listOf<String?>(key.raw), sent)
        assertEquals(0, waiting)
    }

    @Test
    fun `one that landed although no answer came is closed by its key`() = runBlocking {
        takeWithoutTheServer()
        comeBack()
        val row = world.outbox.snapshot().single()
        val entry = OutboxQueue.Payloads.decode<OutboxQueue.Payloads.ReminderIntake>(row.payload).entry
        repo.replayReminderIntake(entry, idempotencyKey = key.raw)
        heldByTheVersionBefore()
        server.requests.clear()
        replay.runOnce()
        assertEquals(emptyList<String?>(), sent)
        assertEquals(0, waiting)
        assertEquals(1, doses.live.size)
        assertEquals("nobody is told of a second dose", emptyList<MedicationAlreadyTaken>(), told)
    }

    @Test
    fun `without a readable history a held dose waits on`() = runBlocking {
        takeWithoutTheServer()
        heldByTheVersionBefore()
        server.requests.clear()
        passes(3)
        assertEquals(emptyList<String?>(), sent)
        assertEquals(1, waiting)
    }

    @Test
    fun `another entry is given up only after a week of refusals by HealthLog itself`() = runBlocking {
        val reading = Measurement(id = "local-1", kind = MetricKind.weight, recordedAt = taken, value = MeasurementValue.Scalar(82.5), source = MeasurementSource.manual)
        server.answer = { proxy }
        try {
            MeasurementsRepository(world.api, outbox = world.outbox).create(reading)
        } catch (error: HLError) {
            check(error.shouldPersistToOutbox) { "$error" }
        }
        heldByTheVersionBefore()
        passes(8 * 24)
        assertEquals("a proxy decides nothing", 1, waiting)
        assertEquals(0, world.outbox.deadLetterCount())
        server.answer = { Answer(500, """{"data":null,"error":"broken"}""") }
        passes(1)
        assertEquals(0, waiting)
        assertEquals("kept, and told", 1, world.outbox.deadLetterCount())
    }
}

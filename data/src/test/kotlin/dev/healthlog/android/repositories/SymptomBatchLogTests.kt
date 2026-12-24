package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `SymptomBatchLogTests.swift`: several symptoms at once, with a server, without one, and with one that refuses. What the page sends stands in `SymptomEventSheetTests`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SymptomBatchLogTests {
    @get:Rule
    val server = TestServer()

    private val at: Instant = Instant.parse("2026-11-30T07:30:00Z")
    private val symptoms = listOf("def-headache", "def-nausea", "def-dizzy")
    private val bodies = symptoms.map { SymptomEventCreate(definitionId = it, occurredAt = at, intensity = 5, note = "  nach dem Aufstehen ", episodeId = "ep-a") }

    @Before
    fun holdTheMoment() = HLClock.hold(at, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private fun definition(request: RecordedRequest): String =
        Json.parseToJsonElement(request.body?.utf8().orEmpty()).jsonObject.getValue("definitionId").jsonPrimitive.content

    private fun created(request: RecordedRequest) = definition(request).let {
        Answer(201, """{"data":{"id":"ev-$it","definitionId":"$it","occurredAt":"2026-11-30T07:30:00Z","intensity":5,"note":null,"episodeId":"ep-a"},"error":null}""")
    }

    private fun keys(): Set<String?> = server.requests.map { it.headers["Idempotency-Key"] }.toSet()

    private fun replay(world: World) = OutboxReplayService(
        outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), illnessRepo = IllnessRepository(world.api, world.outbox),
        currentUserProvider = { "hermetic-user" }, clock = { at }, pause = {},
    )

    @Test
    fun `with a server every pick is one request under a key of its own`() = runBlocking {
        server.answer = ::created
        val world = World(server)
        val outcome = SymptomEventsRepository(world.api, world.outbox).createAll(bodies)
        assertNull(outcome.failure)
        assertEquals(symptoms, outcome.saved)
        assertEquals(0, outcome.queued)
        assertEquals(List(3) { "POST /api/symptoms/events" }, server.asked)
        assertEquals(symptoms, server.requests.map(::definition))
        assertEquals(3, keys().size)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `without a server every pick waits and goes out under the key of its first send`() = runBlocking {
        server.answer = { Answer(503) }
        val world = World(server)
        val outcome = SymptomEventsRepository(world.api, world.outbox).createAll(bodies)
        assertNull(outcome.failure)
        assertEquals(symptoms, outcome.saved)
        assertEquals(3, outcome.queued)
        val rows = world.outbox.snapshot()
        assertTrue("$rows", rows.size == 3 && rows.all { it.kind == OutboxKind.createSymptomEvent })
        val stored = rows.map { OutboxQueue.Payloads.decode<IllnessOutboxPayloads.CreateSymptomEvent>(it.payload).body }
        assertEquals(bodies.toSet(), stored.toSet())
        val first = keys()

        server.requests.clear()
        server.answer = ::created
        replay(world).runOnce()
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(symptoms.toSet(), server.requests.map(::definition).toSet())
        assertEquals("a write that had landed is not booked twice", first, keys())
    }

    @Test
    fun `a refusal stops the run, and nothing of it is kept`() = runBlocking {
        server.answer = { if (definition(it) == "def-nausea") Answer.refusal(422, "symptoms.episode.notOpen") else created(it) }
        val world = World(server)
        val outcome = SymptomEventsRepository(world.api, world.outbox).createAll(bodies)
        assertEquals(listOf("def-headache"), outcome.saved)
        assertTrue("${outcome.failure}", SymptomEventsRepository.isEpisodeNotOpen(checkNotNull(outcome.failure)))
        assertEquals("the rest is not sent", listOf("def-headache", "def-nausea"), server.requests.map(::definition))
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `without an outbox nothing counts as saved`() = runBlocking {
        server.answer = { Answer(503) }
        val outcome = SymptomEventsRepository(World(server).api).createAll(bodies)
        assertTrue(outcome.saved.isEmpty())
        assertNotNull(outcome.failure)
    }
}

package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Two changes of one record reach the server in the order they were made. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxOrderTest {
    @get:Rule
    val server = TestServer()

    private val now: Instant = Instant.parse("2026-12-24T08:00:00Z")
    private var clock = now
    private val down = Answer(503)

    /** The dose and the state of med-1 as the server keeps them. */
    private var dose = "2,5 mg"
    private var active = true

    @Before
    fun holdTheMoment() = HLClock.hold(now, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private val keeps: (mockwebserver3.RecordedRequest) -> Answer = { request ->
        if (request.method == "PUT") {
            val body = Json.parseToJsonElement(request.body?.utf8().orEmpty()).jsonObject
            body["dose"]?.let { dose = it.jsonPrimitive.content }
            body["active"]?.let { active = it.jsonPrimitive.content.toBoolean() }
        }
        Answer.data("""{"id":"med-1","name":"Lisinopril","dose":"$dose","active":$active,"schedules":[]}""")
    }

    private fun replay(world: World, repo: MedicationsRepository) = OutboxReplayService(
        outbox = world.outbox,
        medicationsRepo = repo,
        currentUserProvider = { world.keychain.getString(KeychainKey.userID) },
        clock = { clock },
        pause = {},
    )

    private suspend fun attempt(write: suspend () -> Unit): HLError? = try {
        write()
        null
    } catch (error: HLError) {
        error
    }

    /** A pass the queue asked for by itself may be the one that does the work. */
    private suspend fun OutboxReplayService.settle(world: World) {
        runOnce()
        repeat(500) {
            if (world.outbox.pendingCount() == 0) return
            delay(10)
        }
    }

    private fun patch(dose: String) = MedicationsRepository.MedicationPatch(dose = dose)
    private fun writes() = server.requests.filter { it.method != "GET" }.map { "${it.method} ${it.url.encodedPath} ${it.body?.utf8().orEmpty()}" }

    @Test
    fun `the newer dose stands after the older one went out late`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        val service = replay(world, repo)
        attempt { repo.update("med-1", patch("5 mg")) }
        server.answer = keeps
        attempt { repo.update("med-1", patch("10 mg")) }
        service.settle(world)
        assertEquals("10 mg", dose)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `taking an archiving back stands, whichever of the two had to wait`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        val service = replay(world, repo)
        attempt { repo.archive("med-1") }
        server.answer = keeps
        attempt { repo.update("med-1", MedicationsRepository.MedicationPatch(active = true)) }
        service.settle(world)
        assertEquals(true, active)
        assertEquals(emptyList<String>(), server.asked.filter { it.startsWith("DELETE") })
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `an older change in its pause holds the newer one back`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        val service = replay(world, repo)
        attempt { repo.update("med-1", patch("5 mg")) }
        // The attempt failed and is noted: the row rests for a minute.
        service.runOnce()
        world.outbox.enqueue(
            OutboxQueue.Operation(
                kind = OutboxKind.updateMedication, createdAt = now.plusSeconds(1),
                payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateMedication("med-1", patch("10 mg"))),
            ),
        )
        server.requests.clear()
        server.answer = keeps
        service.runOnce()
        assertEquals("nothing overtakes", emptyList<String>(), writes())
        clock = now.plusSeconds(61)
        service.runOnce()
        assertEquals("10 mg", dose)
        assertEquals(2, writes().size)
    }

    @Test
    fun `another record waits for nobody`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        attempt { repo.update("med-1", patch("5 mg")) }
        server.requests.clear()
        server.answer = keeps
        assertEquals(null, attempt { repo.update("med-2", patch("10 mg")) })
        assertEquals(listOf("PUT /api/medications/med-2"), server.asked)
        assertEquals(1, world.outbox.pendingCount())
    }

    @Test
    fun `a change that waits its turn goes out without anybody asking`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        replay(world, repo)
        attempt { repo.update("med-1", patch("5 mg")) }
        server.answer = keeps
        val told = attempt { repo.update("med-1", patch("10 mg")) }
        assertTrue("it is saved, and says so", told?.shouldPersistToOutbox == true)
        repeat(500) { if (world.outbox.pendingCount() > 0) delay(10) }
        assertEquals("10 mg", dose)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `two changes at once keep their order`() = runBlocking {
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        replay(world, repo)
        val gate = CompletableDeferred<Unit>()
        server.answer = { request ->
            if ("5 mg" in request.body?.utf8().orEmpty()) runBlocking { gate.await() }
            keeps(request)
        }
        val first = async(Dispatchers.Default) { attempt { repo.update("med-1", patch("5 mg")) } }
        while (server.requests.isEmpty()) delay(10)
        attempt { repo.update("med-1", patch("10 mg")) }
        assertEquals("the second waits for the first", 1, server.requests.size)
        gate.complete(Unit)
        assertEquals(null, first.await())
        repeat(500) { if (world.outbox.pendingCount() > 0) delay(10) }
        assertEquals("10 mg", dose)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `an older change that was given up is not sent over a newer one`() = runBlocking {
        server.answer = keeps
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        val old = OutboxQueue.Operation(
            kind = OutboxKind.updateMedication, createdAt = now.minusSeconds(60),
            payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateMedication("med-1", patch("5 mg"))),
        )
        world.outbox.enqueue(old)
        world.outbox.markDeadLetter(old.id, now = now)
        assertEquals("it keeps nobody waiting", null, attempt { repo.update("med-1", patch("10 mg")) })
        assertEquals(0, world.outbox.deadLetterCount())
        assertEquals("10 mg", dose)
    }

    /** Every kind says what it changes, or that it changes nothing that is there. A new one does not compile without. */
    @Test
    fun `whatever may be sent again at any age has its place in the order`() {
        val everything = """{"id":"a","ids":["a","b"],"eventId":"a","logId":"a","itemId":"a","metricID":"m","entryID":"a","episodeId":"a",
            "write":{"date":"2026-12-24"},"body":{"date":"2026-12-24"}}"""
        fun targets(kind: OutboxKind) = OutboxQueue.Operation(kind = kind, payload = everything.encodeUtf8()).targetKeys
        val inOrderByThemselves = setOf(
            // The server finds the slot of a dose, and answers a second take.
            OutboxKind.takeMedication, OutboxKind.logMedicationIntake,
            // One request changes several days.
            OutboxKind.cyclePeriod,
            // An answer to one question each.
            OutboxKind.coachAboutMeAdopt, OutboxKind.coachAboutMeDismissQuestion,
        ) + OutboxReplayService.externalIdDedupedKinds
        assertEquals(inOrderByThemselves, resendSafeAtAnyAge.filter { targets(it).isEmpty() }.toSet())
        assertEquals("what is new changes nothing", emptyList<OutboxKind>(), OutboxKind.entries.filter { it !in resendSafeAtAnyAge && targets(it).isNotEmpty() })
        assertEquals(targets(OutboxKind.updateLab), targets(OutboxKind.deleteLab))
        assertEquals(setOf("lab:a", "lab:b"), targets(OutboxKind.restoreLabs))
        assertEquals(setOf("customMetricEntry:a"), targets(OutboxKind.updateCustomMetricEntry))
        assertEquals("another day is another record", setOf("illness:a/day:2026-12-24"), targets(OutboxKind.upsertIllnessDayLog))
        assertEquals("an unreadable row holds nobody back", emptySet<String>(), OutboxQueue.Operation(kind = OutboxKind.updateLab, payload = "?".encodeUtf8()).targetKeys)
    }

    /** "It waits" is no failure, and "refused" is not "it waits". */
    @Test
    fun `a write says what became of it`() = runBlocking {
        val world = World(server)
        fun op() = OutboxQueue.Operation(kind = OutboxKind.createMedication, payload = "{}".encodeUtf8())
        assertEquals(WriteDelivery.Landed(7), world.outbox.deliver(op()) { 7 })
        assertEquals(0, world.outbox.pendingCount())
        for (reason in listOf(HLError.Offline, HLError.Network(HLError.Underlying.Timeout), HLError.Server(503, null, "down"), HLError.Unauthorized)) {
            val waiting = op()
            assertEquals(WriteDelivery.Queued(reason), world.outbox.deliver(waiting) { throw reason })
            assertEquals(listOf(waiting.id), world.outbox.snapshot().map { it.id })
            world.outbox.remove(waiting.id)
        }
        val no = HLError.Server(422, "refused", "No")
        assertEquals(no, attempt { world.outbox.deliver(op()) { throw no } })
        assertEquals(0, world.outbox.pendingCount())
    }

    /** `resolveEntityId`: a real id is never rewritten, a made-up one is once the server gave the real one. */
    @Test
    fun `only an id the app made up is replaced`() {
        val world = World(server)
        val service = replay(world, MedicationsRepository(world.api, world.outbox))
        fun op(entity: String?) = OutboxQueue.Operation(
            kind = OutboxKind.deleteCustomMetricEntry, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMedication("x")), clientEntityId = entity,
        )
        assertEquals("the entry does not take the place of its metric", "metric-1", service.resolveEntityId("metric-1", op("entry-1")))
        assertEquals("server-1", service.resolveEntityId("local-1", op("server-1")))
        assertEquals("local-1", service.resolveEntityId("local-1", op("optimistic-2")))
        assertEquals("metric-1", service.resolveEntityId("metric-1", op(null)))
        service.idRemap["local-1"] = "server-2"
        assertEquals("server-2", service.resolveEntityId("local-1", op("entry-1")))
    }
}

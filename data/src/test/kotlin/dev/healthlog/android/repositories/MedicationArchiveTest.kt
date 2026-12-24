package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.time.ZoneId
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

/** `DELETE` of a medication erases it with every dose ever recorded. The archive never asks for that. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationArchiveTest {
    @get:Rule
    val server = TestServer()

    private val now: Instant = Instant.parse("2026-12-24T08:00:00Z")
    private val down = Answer(503)
    private val archived = Answer.data("""{"id":"med-1","name":"Lisinopril","dose":"5 mg","active":false,"schedules":[]}""")

    @Before
    fun holdTheMoment() = HLClock.hold(now, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private fun replay(world: World, repo: MedicationsRepository) = OutboxReplayService(
        outbox = world.outbox,
        medicationsRepo = repo,
        currentUserProvider = { world.keychain.getString(KeychainKey.userID) },
        clock = { now },
        pause = {},
    )

    private suspend fun attempt(write: suspend () -> Unit): HLError? = try {
        write()
        null
    } catch (error: HLError) {
        error
    }

    private fun writes() = server.requests.filter { it.method != "GET" }.map { "${it.method} ${it.url.encodedPath} ${it.body?.utf8().orEmpty()}" }

    @Test
    fun `archiving asks for a change and never for the end of the record`() = runBlocking {
        server.answer = { archived }
        val world = World(server)
        MedicationsRepository(world.api, world.outbox).archive("med-1")
        assertEquals(listOf("""PUT /api/medications/med-1 {"active":false}"""), writes())
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `an archiving that waits goes out as the same change`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox)
        assertTrue(attempt { repo.archive("med-1") }?.shouldPersistToOutbox == true)
        server.requests.clear()
        server.answer = { archived }
        replay(world, repo).runOnce()
        assertEquals(listOf("""PUT /api/medications/med-1 {"active":false}"""), writes())
        assertEquals(0, world.outbox.pendingCount())
    }

    /** A row an earlier build left in the queue. */
    @Test
    fun `a waiting deletion of an earlier build archives as well`() = runBlocking {
        server.answer = { archived }
        val world = World(server)
        val row = OutboxQueue.Operation(kind = OutboxKind.deleteMedication, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMedication("med-1")))
        world.outbox.enqueue(row)
        replay(world, MedicationsRepository(world.api, world.outbox)).runOnce()
        assertEquals(listOf("""PUT /api/medications/med-1 {"active":false}"""), writes())
        assertEquals(row.idempotencyKey, server.requests.single().headers["Idempotency-Key"])
        assertEquals(0, world.outbox.pendingCount())
    }
}

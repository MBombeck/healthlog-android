package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A write that found no server waits, and goes out later for the account that made it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val key = IdempotencyKey(raw = "00000000-0000-4000-8000-000000000001")
    private val down = Answer(503)
    private val saved = Answer.data("""{"entries":[{"index":0,"status":"updated","id":"intake-1","slotInstant":"2026-12-23T06:00:00.000Z"}]}""")
    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")

    @Before
    fun holdTheMoment() = HLClock.hold(now, ZoneId.of("Europe/Berlin"))

    @After
    fun letGo() = HLClock.release()

    private fun replay(world: World, repo: MedicationsRepository, clock: () -> Instant = { now }) = OutboxReplayService(
        outbox = world.outbox,
        medicationsRepo = repo,
        currentUserProvider = { world.keychain.getString(KeychainKey.userID) },
        clock = clock,
        pause = {},
    )

    /** On a server that refuses a second dose by itself, or the history is read before each. */
    private fun repository(world: World) = MedicationsRepository(
        world.api, world.outbox,
        capabilityDefaults = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.bulkAlreadyTaken), it) },
    )

    private suspend fun take(repo: MedicationsRepository): Throwable? = try {
        repo.recordFromReminder("med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = now, idempotencyKey = key)
        null
    } catch (error: HLError) {
        error
    }

    @Test
    fun `a dose waits without a server and lands under the same key`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = repository(world)
        val error = take(repo) as HLError
        assertTrue("$error", error.shouldPersistToOutbox)
        assertEquals(listOf("hermetic-user"), world.outbox.snapshot().map { it.ownerUserID })

        server.requests.clear()
        server.answer = { saved }
        replay(world, repo).runOnce()
        assertEquals(listOf("POST /api/medications/intake/bulk"), server.asked)
        assertEquals(key.raw, server.requests.single().headers["Idempotency-Key"])
        assertEquals(0, world.outbox.pendingCount())
    }

    /** What Android does to a dose from a reminder: the process is gone, the network comes back, and the server is one that has not said what it can do. */
    @Test
    fun `a dose whose history cannot be read waits for as long as that lasts, and then lands`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox, capabilityDefaults = InMemoryUserDefaults())
        take(repo)

        var history = Answer.data("{}")
        server.requests.clear()
        server.answer = { if (it.method == "GET") history else saved }
        var later = now
        repeat(3) {
            later = later.plusSeconds(7200)
            replay(world, repo) { later }.runOnce()
        }
        assertTrue("${server.asked}", server.asked.isNotEmpty() && server.asked.all { it == "GET /api/medications/med-1/intake" })
        assertEquals("the dose is still there", 1, world.outbox.pendingCount())

        history = Answer.data("""{"events":[],"meta":{"total":0,"limit":200,"offset":0}}""")
        replay(world, repo) { later.plusSeconds(7200) }.runOnce()
        assertEquals("POST /api/medications/intake/bulk", server.asked.last())
        assertEquals(key.raw, server.requests.last().headers["Idempotency-Key"])
        assertEquals(0, world.outbox.pendingCount())
    }

    /** Memory goes with the process: a dose in it counted as saved, its reminder went, and nobody had it. */
    @Test
    fun `a dose is not saved while the file of the outbox cannot be opened`() = runBlocking {
        val file = context.getDatabasePath(OutboxStore.storeName)
        // A folder in its place: not broken, only not to be opened.
        assertTrue(file.mkdirs())
        val world = World(server)
        val outbox = OutboxQueue(OutboxStore.recoverOrDegradeStore(context, PlainOutboxPayloads()), currentOwnerProvider = { "hermetic-user" })
        val repo = MedicationsRepository(world.api, outbox, capabilityDefaults = InMemoryUserDefaults())
        var isStored = false
        suspend fun take() = runCatching {
            repo.recordFromReminderReturningReceipt("med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = now, idempotencyKey = key, onPersisted = { isStored = true })
        }

        server.answer = { down }
        val error = take().exceptionOrNull()
        assertTrue("$error", error is HLError.NotPersisted)
        assertFalse("the reminder stands", isStored)
        assertEquals(0, outbox.pendingCount())

        server.answer = { if (it.method == "GET") Answer.data("""{"events":[],"meta":{}}""") else saved }
        assertEquals("intake-1", take().getOrThrow()?.rowID)
        assertTrue("nothing was moved or deleted", file.isDirectory)
    }

    /** A dose that waits in the file, and the file at the next start after [between]. */
    private suspend fun nextStart(between: (File) -> Unit, check: suspend (MedicationsRepository, OutboxQueue, ResolvedDoseLedger) -> Unit) {
        val world = World(server)
        val ledger = ResolvedDoseLedger(folder.root.resolve("doses.json"))
        suspend fun start(): Pair<MedicationsRepository, OutboxQueue> {
            val outbox = OutboxQueue(OutboxStore.recoverOrDegradeStore(context, PlainOutboxPayloads()), currentOwnerProvider = { "hermetic-user" })
            val swr = SWRCoordinator(SWRCache.makeInMemory(context), object : ReachabilityProviding {
                override val isOnlineStream = MutableStateFlow(false)
                override suspend fun isCurrentlyOnline() = false
            })
            return MedicationsRepository(world.api, outbox, swr, ledger, InMemoryUserDefaults()) to outbox
        }
        server.answer = { down }
        take(start().first)
        assertEquals("the dose waits", listOf(true), ledger.read().map { it.isAwaitingUpload })
        between(context.getDatabasePath(OutboxStore.storeName))
        // The process may end before anything was settled.
        start()
        val (repo, outbox) = start()
        check(repo, outbox, ledger)
    }

    private fun breakFile(file: File) {
        for (suffix in listOf("-wal", "-shm")) file.resolveSibling(file.name + suffix).delete()
        file.writeBytes(ByteArray(8192) { 7 })
    }

    @Test
    fun `a dose that waited in a broken file is open again, and the person hears of it once`() = runBlocking {
        val told = mutableListOf<OutboxDiscardNotice>()
        nextStart(::breakFile) { repo, outbox, ledger ->
            val kept = context.getDatabasePath(OutboxStore.storeName).parentFile!!.listFiles()!!.filter { ".corrupt-" in it.name }
            assertEquals("the broken file is kept as it was", listOf(8192L), kept.map { it.length() })
            val replay = OutboxReplayService(outbox = outbox, medicationsRepo = repo, currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {})
            replay.attachDiscardSink { told += it }
            repeat(2) {
                repo.reconcileOwnDoseNotes(owner = "hermetic-user")
                replay.reportUnreadableRows()
            }
            assertEquals("it was never sent, so it does not count as taken", emptyList<Any>(), ledger.read())
            assertEquals(listOf(OutboxDiscardNotice.Reason.payloadUnreadable), told.map { it.reason })
        }
    }

    @Test
    fun `a dose that waits in a file that cannot be opened now goes on waiting`() = runBlocking {
        val aside = folder.root.resolve("aside")
        nextStart({ file ->
            for (suffix in listOf("-wal", "-shm")) file.resolveSibling(file.name + suffix).delete()
            assertTrue(file.renameTo(aside) && file.mkdirs())
        }) { repo, _, ledger ->
            repo.reconcileOwnDoseNotes(owner = "hermetic-user")
            assertEquals("nobody can say what became of it", listOf(true), ledger.read().map { it.isAwaitingUpload })
        }
    }

    @Test
    fun `what the server refuses is not kept`() = runBlocking {
        server.answer = { Answer.refusal(422, "medications.intake.invalid", "No such dose") }
        val world = World(server)
        val error = take(repository(world))
        assertEquals(HLError.Server(422, "medications.intake.invalid", "No such dose"), error)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `a waiting dose is never sent for somebody else`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = repository(world)
        take(repo)
        server.requests.clear()
        server.answer = { saved }

        world.keychain.setString("somebody-else", KeychainKey.userID)
        replay(world, repo).runAfterSignIn()
        assertEquals(emptyList<String>(), server.asked)
        assertEquals(1, world.outbox.pendingCount())

        world.keychain.setString("hermetic-user", KeychainKey.userID)
        replay(world, repo).runAfterSignIn()
        assertEquals(listOf("POST /api/medications/intake/bulk"), server.asked)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `a signed-out write belongs to the account that just left`() = runBlocking {
        server.answer = { Answer.data("{}") }
        val world = World(server)
        world.auth.logout()
        world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.deleteMedication, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMedication("med-1"))))
        assertEquals("hermetic-user", world.outbox.snapshot().single().ownerUserID)
    }

    @Test
    fun `an old attempt waits its minute`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = repository(world)
        take(repo)
        var clock = now
        val service = replay(world, repo) { clock }
        service.runOnce()
        server.requests.clear()
        service.runOnce()
        assertEquals("a second pass at once", emptyList<String>(), server.asked)
        clock = now.plusSeconds(61)
        server.answer = { saved }
        service.runOnce()
        assertEquals(listOf("POST /api/medications/intake/bulk"), server.asked)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `waiting rows are changed and taken back`() = runBlocking {
        server.answer = { down }
        val world = World(server)
        val repo = repository(world)
        take(repo)
        val withdrawn = world.outbox.withdrawPending { it.kind == OutboxKind.takeMedication }
        assertTrue("$withdrawn", withdrawn is PendingWithdrawal.Withdrawn)
        assertEquals(PendingWithdrawal.Absent, world.outbox.withdrawPending { true })
        assertEquals(0, world.outbox.pendingCount())
    }
}

package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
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

/** Marking a dose: at once on the page, then on the server, and back when it was a mistake or refused. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationsStoreTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private var write: () -> Answer = { saved }

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
        server.answer = { request ->
            when {
                request.method != "GET" -> write()
                request.url.encodedPath == "/api/medications" ->
                    Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[]}]""")
                request.url.queryParameter("scope") == "today" -> Answer.data("""[{"id":"intake-1","medicationId":"med-1","scheduledAt":"2026-12-23T07:00:00.000Z","status":"pending"}]""")
                else -> Answer.data("[]")
            }
        }
    }

    @After
    fun release() {
        HLClock.release()
        Dispatchers.resetMain()
        main.close()
    }

    /** What a dose is answered with. It names the row and the slot, and leaves the rest to the next list. */
    private val saved = Answer.data("""{"entries":[{"index":0,"status":"updated","id":"intake-1","slotInstant":"2026-12-23T07:00:00.000Z"}]}""")

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private fun store(undo: UndoCoordinator? = null): MedicationsStore {
        val world = World(server)
        val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.bulkAlreadyTaken), it) }
        return MedicationsStore(MedicationsRepository(world.api, world.outbox, capabilityDefaults = defaults), undoCoordinator = undo, capabilityDefaults = defaults)
    }

    @Test
    fun `a dose shows as taken before the server has answered`() = onMain {
        val store = store()
        store.load()
        assertEquals(listOf(IntakeStatus.pending), store.todayIntakes.map { it.status })

        val gate = CompletableDeferred<Unit>()
        write = { runBlocking { gate.await() }.let { saved } }
        val writing = async { store.markIntakeQuick("intake-1", IntakeStatus.taken, now) }
        while (server.requests.none { it.method == "POST" }) delay(10)
        assertEquals(listOf(IntakeStatus.taken), store.todayIntakes.map { it.status })
        assertTrue(store.isMarking("intake-1"))
        gate.complete(Unit)
        assertEquals(MedicationsStore.WriteOutcome.Success, writing.await())
        assertEquals(listOf(IntakeStatus.taken), store.todayIntakes.map { it.status })
    }

    @Test
    fun `a refused dose is open again, and the page says why`() = onMain {
        val store = store()
        store.load()
        write = { Answer.refusal(422, "medications.intake.invalid", "No such dose") }
        val outcome = store.markIntakeQuick("intake-1", IntakeStatus.taken, now)
        assertEquals(MedicationsStore.WriteOutcome.Failed(HLError.Server(422, "medications.intake.invalid", "No such dose")), outcome)
        assertEquals(listOf(IntakeStatus.pending), store.todayIntakes.map { it.status })
        assertNotNull(store.error)
    }

    @Test
    fun `a dose without a connection stays taken`() = onMain {
        val store = store()
        store.load()
        write = { Answer(503) }
        assertEquals(MedicationsStore.WriteOutcome.Queued, store.markIntakeQuick("intake-1", IntakeStatus.taken, now))
        assertEquals(listOf(IntakeStatus.taken), store.todayIntakes.map { it.status })
        // As on iOS the page knows both: it is noted, and the server was not there.
        assertTrue("${store.error}", store.error?.shouldPersistToOutbox == true)
    }

    @Test
    fun `taking can be undone`() = onMain {
        val undo = UndoCoordinator()
        val store = store(undo)
        store.load()
        store.markIntakeQuickUndoable("intake-1", IntakeStatus.taken, now)
        assertNotNull(undo.current)
        write = { Answer.data("""{"deleted":true}""") }
        undo.performUndo()
        assertEquals("the row goes, the server cannot be told to open it", "DELETE /api/medications/med-1/intake/intake-1", server.asked.last { !it.startsWith("GET") })
        assertNull(undo.current)
        assertEquals(listOf(IntakeStatus.pending), store.todayIntakes.map { it.status })
    }
}

package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.services.MedicationTakeInstant
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.ResolvedDose
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `MedicationsStoreUndoMarkTests`, and from `MedicationsStoreQuickMarkRetroLogTests` which moment a mark sends. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationsStoreUndoMarkTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scheduled: Instant = Instant.parse("2026-12-23T07:00:00Z")
    private val now: Instant = scheduled.plusSeconds(3600)
    private val defaults = InMemoryUserDefaults()
    private var reachable = true
    private var taken = false
    private var dueMedication = false

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
        var posted = 0
        server.answer = { request ->
            val path = request.url.encodedPath
            when {
                request.method == "GET" && path == "/api/medications" ->
                    Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[${if (dueMedication) DAILY else ""}]${if (dueMedication) ""","nextDueAt":"$scheduled"""" else ""}}]""")
                request.method == "GET" && request.url.queryParameter("scope") == "today" -> Answer.data(
                    """[{"id":"intake-1","medicationId":"med-1","scheduledAt":"2026-12-23T07:00:00.000Z","status":"${if (taken) "taken" else "pending"}"}]""",
                )
                request.method == "GET" && path == "/api/medications/med-1/intake" -> Answer.data("""{"events":[${if (taken) TAKEN else ""}],"meta":{}}""")
                request.method == "GET" -> Answer.data("[]")
                !reachable -> Answer(503)
                request.method == "DELETE" -> Answer.data("null").also { taken = false }
                // The server writes taken, skipped and snoozed. An open row posted back is refused.
                ++posted > 1 -> Answer(422, """{"data":null,"error":"Invalid enum value"}""")
                else -> Answer.data(
                    """{"entries":[{"index":0,"status":"updated","id":"intake-1","syncVersion":2}]}""",
                ).also { taken = true }
            }
        }
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private val world by lazy { World(server) }

    private suspend fun store(ledger: ResolvedDoseLedger = ResolvedDoseLedger(url = null)) = MedicationsStore(
        MedicationsRepository(world.api, world.outbox, ownDoseLedger = ledger, capabilityDefaults = defaults),
        resolvedDoseLedger = ledger, capabilityDefaults = defaults,
    ).apply { load() }

    private fun sent(method: String) = server.requests.filter { it.method == method }

    private fun MedicationsStore.states() = todayIntakes.map { it.status }

    @Test
    fun `the undo of a dose deletes the row it wrote and never posts an open one`() = onMain {
        MedicationCapabilities.record(setOf(MedicationCapability.undoPrecondition), defaults)
        val store = store()
        val (outcome, undo) = store.markIntakeQuickReturningUndo("intake-1", IntakeStatus.taken, now)
        assertEquals(MedicationsStore.WriteOutcome.Success, outcome)
        val token = checkNotNull(undo)
        assertEquals(IntakeStatus.pending, (token.kind as MedicationsStore.IntakeMarkUndo.Kind.RealIntake).snapshot.status)
        assertEquals("intake-1", token.mark.rowId)
        assertTrue(token.mark.writeKey.isNotEmpty())

        store.undoIntakeMark(token)
        assertEquals(listOf(IntakeStatus.pending), store.states())
        assertEquals(1, sent("POST").size)
        val delete = sent("DELETE").single().url
        assertEquals("/api/medications/med-1/intake/intake-1", delete.encodedPath)
        assertEquals("2", delete.queryParameter("expectedSyncVersion"))
        assertNull(store.error)
    }

    @Test
    fun `a server that checks nothing is read first, and a dose of somebody else stands`() = onMain {
        val store = store()
        val undo = store.markIntakeQuickReturningUndo("intake-1", IntakeStatus.taken, now).second
        // The row of this server names another write than the one of this tap.
        store.undoIntakeMark(checkNotNull(undo))
        assertEquals(0, sent("DELETE").size)
        assertTrue(sent("GET").any { it.url.encodedPath == "/api/medications/med-1/intake" })
        assertEquals(listOf(IntakeStatus.taken), store.states())
    }

    @Test
    fun `the undo of a dose that got no answer takes it out of the queue, and asks the server for it later`() = onMain {
        val store = store()
        reachable = false
        val (outcome, undo) = store.markIntakeQuickReturningUndo("intake-1", IntakeStatus.taken, now)
        assertEquals(MedicationsStore.WriteOutcome.Queued, outcome)
        assertEquals(1, world.outbox.snapshot().size)
        store.undoIntakeMark(checkNotNull(undo))
        assertEquals(listOf(IntakeStatus.pending), store.states())
        assertEquals("it must never be sent again", listOf(OutboxKind.undoUnansweredIntake), world.outbox.snapshot().map { it.kind })
        assertEquals(0, sent("DELETE").size)
    }

    /** The list keeps what the server said last: the slot is the next dose there until it answers again. */
    @Test
    fun `a dose settled without a connection is not the next one, and is again after the undo`() = onMain {
        dueMedication = true
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) {
            reachable = true
            val store = store()
            fun next() = store.dueMedications.single().nextDueAt
            assertEquals(scheduled, next())
            reachable = false
            val undo = store.markIntakeQuickReturningUndo("intake-1", status, now).second
            assertEquals("the list itself is as it was read", scheduled, store.medications.single().nextDueAt)
            assertEquals("$status", scheduled.plusSeconds(86_400), next())
            store.undoIntakeMark(checkNotNull(undo))
            assertEquals("$status taken back", scheduled, next())
        }
    }

    @Test
    fun `a dose the ledger alone knows is not the next one either`() = onMain {
        dueMedication = true
        val store = store(ResolvedDoseLedger(folder.root.resolve("ledger.json")))
        val tomorrow = scheduled.plusSeconds(86_400)
        store.resolvedDoseLedger.record(ResolvedDose(medicationId = "med-1", slotAt = scheduled, takenAt = now, recordedAt = now.plusSeconds(1)))
        assertEquals("taken on another device", tomorrow, store.dueMedications.single().nextDueAt)
        store.resolvedDoseLedger.record(
            ResolvedDose(
                medicationId = "med-1", slotAt = tomorrow, takenAt = now, origin = ResolvedDose.ownWriteOrigin, writeKey = "k", awaitsUpload = true,
            ),
        )
        store.load(force = true)
        assertEquals("one of another day that waits stays settled under a newer list", 1, store.settledDoses().count { it.slotAt == tomorrow })
    }

    @Test
    fun `a mark that failed cannot be undone`() = onMain {
        MedicationCapabilities.record(setOf(MedicationCapability.undoPrecondition), defaults)
        val store = store()
        store.markIntakeQuickReturningUndo("intake-1", IntakeStatus.taken, now).second?.let { store.undoIntakeMark(it) }
        // The second write is refused by this server.
        val (outcome, undo) = store.markIntakeQuickReturningUndo("intake-1", IntakeStatus.taken, now)
        assertTrue("$outcome", outcome is MedicationsStore.WriteOutcome.Failed)
        assertNull(undo)
        assertEquals(listOf(IntakeStatus.pending), store.states())
    }

    private fun bodyOfTheMark() = sent("POST").last().body?.utf8().orEmpty()

    @Test
    fun `a late mark sends the tap where the server keeps it on its slot, else the slot`() = onMain {
        store().markIntakeQuick("intake-1", IntakeStatus.taken, now)
        assertTrue(bodyOfTheMark(), "\"takenAt\":\"2026-12-23T07:00:00" in bodyOfTheMark())
        MedicationCapabilities.record(setOf(MedicationCapability.alreadyTaken), defaults)
        taken = false
        store().markIntakeQuick("intake-1", IntakeStatus.taken, now)
        assertTrue(bodyOfTheMark(), "\"takenAt\":\"2026-12-23T08:00:00" in bodyOfTheMark())
    }

    @Test
    fun `the moment of a dose`() {
        val current = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.alreadyTaken), it) }
        val older = InMemoryUserDefaults()
        assertEquals(now, MedicationTakeInstant.takenAt(slot = scheduled, now = now, defaults = current))
        assertEquals(scheduled, MedicationTakeInstant.takenAt(slot = scheduled, now = now, defaults = older))
        val early = scheduled.minusSeconds(600)
        assertEquals(listOf(early, early), listOf(current, older).map { MedicationTakeInstant.takenAt(slot = scheduled, now = early, defaults = it) })
        val row = MedicationIntake(id = "intake-1", medicationId = "med-1", scheduledAt = scheduled, takenAt = null, status = IntakeStatus.taken)
        assertEquals("a dose goes by its slot whatever the row said", scheduled, MedicationsStore.quickMarkTakenAt(row, IntakeStatus.taken, now, older))
        assertEquals("a skip has no time of its own", now, MedicationsStore.quickMarkTakenAt(row, IntakeStatus.skipped, now, older))
    }

    private companion object {
        const val DAILY = """{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["08:00"],"windowStart":"08:00"}"""

        /** The row of the dose in the history. */
        const val TAKEN =
            """{"id":"intake-1","medicationId":"med-1","scheduledFor":"2026-12-23T07:00:00.000Z","takenAt":"2026-12-23T07:00:00.000Z","skipped":false,"syncVersion":2}"""
    }
}

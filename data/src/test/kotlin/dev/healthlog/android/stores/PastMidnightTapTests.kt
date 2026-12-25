package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.screens.medications.ActiveMedicationsSection
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.RecordedRequest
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

/** `PastMidnightTapTests`: the dose of 23:30, tapped at 00:10, against the store as it runs. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PastMidnightTapTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val berlin = ZoneId.of("Europe/Berlin")
    private val late: Instant = Instant.parse("2026-12-23T22:30:00Z")
    private val tonight: Instant = late.plusSeconds(86_400)
    private var now: Instant = late.plusSeconds(300)
        set(value) {
            field = value
            HLClock.hold(value, berlin)
        }
    private var doses = DoseServer(slots = listOf(late, tonight), now = { now })
    private var times = listOf("23:30")
    private var isDown = false
    private var namesNextDose = false
    private var grace = ""

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val world by lazy { World(server) }
    private val ledger by lazy { ResolvedDoseLedger(folder.root.resolve("ledger.json")) }
    private val swr by lazy { SWRCoordinator(SWRCache.makeInMemory(context), Online) }
    private val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), it) }

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        now = late.plusSeconds(300)
        server.answer = ::answer
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    /** The first open slot to come, as the server names it. */
    private fun nextDue(): String {
        if (!namesNextDose) return ""
        val next = doses.live.filter { it.scheduledFor > now && !it.holdsAnswer }.minOfOrNull { it.scheduledFor }
        return """"nextDueAt":${next?.let { "\"$it\"" }},"""
    }

    private fun answer(request: RecordedRequest): Answer {
        if (isDown) return Answer(503)
        val url = request.url
        val reply = doses.answer(request.method, url.encodedPath, url.queryParameterNames.associateWith { url.queryParameter(it) }, request.body?.utf8().orEmpty())
        return when {
            reply != null -> Answer(reply.status, reply.body)
            url.encodedPath == "/api/medications" -> Answer.data(
                """[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"createdAt":"2026-01-01T00:00:00Z",${nextDue()}"schedules":[{"windowStart":"${times.first()}",$grace"timesOfDay":[${times.joinToString { "\"$it\"" }}]}]}]""",
            )
            else -> Answer.data("[]")
        }
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private fun store(ledger: ResolvedDoseLedger = this.ledger) = MedicationsStore(
        MedicationsRepository(world.api, world.outbox, swr, ledger, defaults), swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults,
    ).also { it.profileTimeZoneProvider = { berlin } }

    private fun pastMidnight() {
        now = Instant.parse("2026-12-23T23:10:00Z")
    }

    /** The app is open over midnight. */
    private suspend fun openOverMidnight(): MedicationsStore = store().apply {
        load(force = true)
        pastMidnight()
        load(force = true)
    }

    private val MedicationsStore.lisinopril: Medication get() = medications.single()

    private fun assertMeansTheEvening(store: MedicationsStore) = assertEquals(late, store.tapDose(store.lisinopril).recorded?.scheduledAt)

    private fun assertAsksAboutTonight(store: MedicationsStore) {
        val tap = store.tapDose(store.lisinopril)
        assertTrue("$tap", tap is MedicationTapDose.Ask)
        assertEquals(tonight, tap.named?.scheduledAt)
        assertEquals(emptyList<Any>(), store.openDosesOverMidnight())
    }

    @Test
    fun `the tap books last evening's slot and leaves tonight's open, and the undo opens it again`() = onMain {
        val store = openOverMidnight()
        assertMeansTheEvening(store)
        val (outcome, undo) = store.markIntakeQuickReturningUndo(checkNotNull(store.tapDose(store.lisinopril).recorded).id, IntakeStatus.taken)
        assertEquals(WriteOutcome.Success, outcome)
        assertEquals(now, doses.at(late)?.takenAt)
        assertNull(doses.at(tonight)?.takenAt)
        assertAsksAboutTonight(store)
        // The answer of the new day knows nothing of it and takes the note of the phone along.
        now = now.plusSeconds(60)
        store.load(force = true)
        assertAsksAboutTonight(store)
        store.undoIntakeMark(checkNotNull(undo))
        assertNull(doses.at(late)?.takenAt)
        assertMeansTheEvening(store)
    }

    @Test
    fun `skipped means the same dose`() = onMain {
        val store = openOverMidnight()
        assertEquals(WriteOutcome.Success, store.markIntakeQuick(checkNotNull(store.tapDose(store.lisinopril).recorded).id, IntakeStatus.skipped))
        assertEquals(true, doses.at(late)?.skipped)
        assertEquals(false, doses.at(tonight)?.skipped)
        assertAsksAboutTonight(store)
    }

    @Test
    fun `without a connection the queue holds the evening's slot`() = onMain {
        val store = openOverMidnight()
        isDown = true
        assertEquals(WriteOutcome.Queued, store.markIntakeQuick(checkNotNull(store.tapDose(store.lisinopril).recorded).id, IntakeStatus.taken))
        assertAsksAboutTonight(store)
        val waiting = world.outbox.snapshot().single()
        assertTrue(waiting.payload.utf8(), "2026-12-23T22:30:00" in waiting.payload.utf8())
        store.load(force = true)
        assertAsksAboutTonight(store)
    }

    @Test
    fun `before the new list is there the plan and the old list say the same`() = onMain {
        val store = store()
        store.load(force = true)
        pastMidnight()
        isDown = true
        assertMeansTheEvening(store)
        store.markIntakeQuick(checkNotNull(store.tapDose(store.lisinopril).recorded).id, IntakeStatus.taken)
        assertAsksAboutTonight(store)
    }

    @Test
    fun `an app started after midnight finds the evening's dose`() = onMain {
        pastMidnight()
        val store = store()
        store.load(force = true)
        assertMeansTheEvening(store)
    }

    @Test
    fun `taken before midnight there is nothing left of it, after a start without a connection either`() = onMain {
        val before = store()
        before.load(force = true)
        before.markIntakeQuick(before.todayIntakes.single { it.scheduledAt == late }.id, IntakeStatus.taken)
        before.load(force = true)
        pastMidnight()
        before.load(force = true)
        assertAsksAboutTonight(before)
        swr.drainPendingWrites()
        isDown = true
        val restarted = store()
        restarted.medications = before.medications
        restarted.load(force = true)
        assertEquals(emptyList<Any>(), restarted.openDosesOverMidnight())
    }

    @Test
    fun `taken on the web it goes with the next look`() = onMain {
        val store = openOverMidnight()
        assertMeansTheEvening(store)
        doses.takenElsewhere(late, at = now)
        now = now.plusSeconds(180)
        store.load(force = true)
        assertAsksAboutTonight(store)
    }

    @Test
    fun `once its window has closed it is not offered any more`() = onMain {
        val store = openOverMidnight()
        now = late.plusSeconds(6 * 3600 + 60)
        store.load(force = true)
        assertAsksAboutTonight(store)
    }

    @Test
    fun `the form means the dose the card means, early in the morning too`() = onMain {
        val evening = Instant.parse("2026-12-23T22:00:00Z")
        val morning = evening.plusSeconds(8 * 3600)
        val tonight = evening.plusSeconds(86_400)
        val twice = listOf("07:00", "23:00")
        val cases = listOf(
            Triple(twice, 2 * 3600L, evening), Triple(twice, 6 * 3600L, morning), Triple(listOf("23:00"), 5 * 3600L + 1_800, evening),
        )
        for ((plan, after, expected) in cases) {
            times = plan
            now = evening.plusSeconds(after)
            doses = DoseServer(slots = listOfNotNull(evening, morning.takeIf { plan.size == 2 }, tonight), now = { now })
            val store = store(ResolvedDoseLedger(folder.root.resolve("form-$after.json"))).also { it.load(force = true) }
            val known = store.formDaySlots(store.lisinopril, day = now) as IntakeSlotAttribution.DaySlots.Known
            val reach = IntakeSlotAttribution.inReach(known.slots, takenAt = now, Calendar(berlin))
            val form = IntakeSlotAttribution.resolve(now, IntakeSlotAttribution.DaySlots.Known(reach), skipped = false, countNear = true)
            assertEquals("$plan at $now", expected, form.scheduledFor ?: form.forceSlotInstant)
            val card = ActiveMedicationsSection.resolveAdHocScheduledFor(store.lisinopril, now, berlin, store.adHocDaySlots(store.lisinopril))
            if (plan.size == 2) assertEquals("$plan at $now", expected, card)
            store.clearOnLogout()
        }
    }

    /** The double says six hours, as the server's own word on the evening's row; a row without that word goes by four. */
    @Test
    fun `eight hours of reminding do not keep last evening's dose on the button`() = onMain {
        val evening = Instant.parse("2026-12-23T22:00:00Z")
        val morning = evening.plusSeconds(8 * 3600)
        grace = """"reminderGraceMinutes":480,"""
        times = listOf("07:00", "23:00")
        doses = DoseServer(slots = listOf(evening, morning, evening.plusSeconds(86_400)), now = { now })
        now = evening.plusSeconds(6 * 3600)
        val store = store().also { it.load(force = true) }
        assertEquals(morning, store.tapDose(store.lisinopril).named?.scheduledAt)
        val known = store.formDaySlots(store.lisinopril, day = now) as IntakeSlotAttribution.DaySlots.Known
        assertEquals(morning, IntakeSlotAttribution.meantSlot(now, known.slots)?.instant)
    }

    @Test
    fun `08 00 forgotten and 12 00 to come, whatever the button`() = onMain {
        val morning = Instant.parse("2026-12-24T07:00:00Z")
        val noon = morning.plusSeconds(4 * 3600)
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped, IntakeStatus.snoozed)) {
            for ((at, expected) in listOf(morning.plusSeconds(9_000) to morning, morning.plusSeconds(11_100) to noon)) {
                now = at
                times = listOf("08:00", "12:00")
                doses = DoseServer(slots = listOf(morning, noon), now = { now })
                val store = store(ResolvedDoseLedger(folder.root.resolve("$status-${expected == noon}.json"))).also { it.load(force = true) }
                val dose = checkNotNull(store.tapDose(store.lisinopril).recorded)
                assertEquals("$status at $at", expected, dose.scheduledAt)
                assertEquals(WriteOutcome.Success, store.markIntakeQuick(dose.id, status))
                val other = if (expected == noon) morning else noon
                assertEquals("$status at $at", IntakeStatus.pending, store.todayIntakes.single { it.scheduledAt == other }.status)
                if (status != IntakeStatus.snoozed) assertTrue(doses.at(expected)?.let { it.skipped || it.takenAt != null } == true)
                store.clearOnLogout()
            }
        }
    }

    /** With today done the button means the early dose of tomorrow. Booked for "now" it would be asked for again in the morning. */
    @Test
    fun `with today done tomorrow's dose is booked on its own slot up to six hours ahead, and asked about before`() = onMain {
        namesNextDose = true
        val today = Instant.parse("2026-12-23T01:00:00Z")
        val tomorrow = today.plusSeconds(86_400)
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) {
            times = listOf("02:00")
            now = today.plusSeconds(300)
            doses = DoseServer(slots = listOf(today, tomorrow, tomorrow.plusSeconds(86_400)), now = { now })
            doses.takenElsewhere(today, at = now)
            val store = store(ResolvedDoseLedger(folder.root.resolve("early-$status.json")))

            now = tomorrow.minusSeconds(6 * 3600 + 60)
            store.load(force = true)
            val before = store.tapDose(store.lisinopril)
            assertTrue("$before", before is MedicationTapDose.Ask)
            assertEquals(tomorrow, before.named?.scheduledAt)

            now = tomorrow.minusSeconds(6 * 3600 - 60)
            val dose = checkNotNull(store.tapDose(store.lisinopril).recorded)
            assertEquals(tomorrow, dose.scheduledAt)
            assertEquals(WriteOutcome.Success, store.markIntakeQuick(dose.id, status))
            if (status == IntakeStatus.taken) assertEquals("the real time", now, doses.at(tomorrow)?.takenAt) else assertEquals(true, doses.at(tomorrow)?.skipped)
            assertEquals("no row beside the slots", 3, doses.live.size)

            for (later in listOf(now.plusSeconds(60), tomorrow.plusSeconds(60))) {
                now = later
                store.load(force = true)
                assertEquals("$status, not asked for again at $later", null, store.tapDose(store.lisinopril).recorded)
            }
            store.clearOnLogout()
        }
    }

    /** What the server calls missed is still open to it. The day is not done, and tomorrow's dose does not stand in for it. */
    @Test
    fun `a missed dose of today keeps tomorrow's from being named`() = onMain {
        namesNextDose = true
        times = listOf("02:00")
        now = Instant.parse("2026-12-23T19:30:00Z")
        doses = DoseServer(slots = listOf(Instant.parse("2026-12-24T01:00:00Z")), now = { now })
        val store = store().also { it.load(force = true) }
        store.todayIntakes = listOf(MedicationIntake("r-1", "med-1", scheduledAt = Instant.parse("2026-12-23T01:00:00Z"), status = IntakeStatus.missed))
        assertEquals(MedicationTapDose.None, store.tapDose(store.lisinopril))
    }

    /** Taken early the list has moved on to tomorrow, and nothing in it says that the slot is open again. */
    @Test
    fun `a dose taken early and deleted while the delete waits is next again, an extra one opens none`() = onMain {
        val store = store().also { it.load(force = true) }
        now = tonight.minusSeconds(4 * 3600)
        isDown = true
        val tomorrow = tonight.plusSeconds(86_400)
        for (isExtra in listOf(false, true)) {
            val filed = if (isExtra) tonight.minusSeconds(180) else tonight
            store.medications = store.medications.map { it.copy(nextDueAt = tomorrow) }
            store.todayIntakes = listOf(MedicationIntake("r-1", "med-1", scheduledAt = filed, takenAt = now, status = IntakeStatus.taken))
            store.forgetTake(MedicationsStore.IntakeTakenBack(medicationId = "med-1", eventId = "r-1"), slotAt = filed)
            store.todayIntakes = emptyList()
            assertEquals("extra: $isExtra", if (isExtra) tomorrow else tonight, store.dueMedications.single().nextDueAt)
            if (!isExtra) assertEquals(tonight, store.tapDose(store.lisinopril).recorded?.scheduledAt)
            store.medications = store.medications.map { it.copy(nextDueAt = tomorrow.plusSeconds(86_400)) }
            store.dropAnsweredReopenings()
            assertEquals("the list says something new", tomorrow.plusSeconds(86_400), store.dueMedications.single().nextDueAt)
        }
    }

    @Test
    fun `another account finds nothing of it`() = onMain {
        val store = openOverMidnight()
        store.clearOnLogout()
        assertNull(store.dayBefore)
    }
}

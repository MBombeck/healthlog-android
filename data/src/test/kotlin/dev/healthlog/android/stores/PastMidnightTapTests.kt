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
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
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
    private var createdAt = "2026-01-01T00:00:00Z"

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val world by lazy { World(server) }
    private val ledger by lazy { ResolvedDoseLedger(folder.root.resolve("ledger.json")) }
    private val shelf by lazy { SWRCache.makeInMemory(context) }
    private val swr by lazy { SWRCoordinator(shelf, Online) }
    private val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), it) }

    /** What each reading of the history said about earlier slots. */
    private val histories = CopyOnWriteArrayList<String?>()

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
        if (url.encodedPath.endsWith("/dose-history")) histories += url.queryParameter("earlierSlots")
        val reply = doses.answer(request.method, url.encodedPath, url.queryParameterNames.associateWith { url.queryParameter(it) }, request.body?.utf8().orEmpty())
        return when {
            reply != null -> Answer(reply.status, reply.body)
            url.encodedPath == "/api/medications" -> Answer.data(
                """[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"createdAt":"$createdAt",${nextDue()}"schedules":[{"windowStart":"${times.first()}",$grace"timesOfDay":[${times.joinToString { "\"$it\"" }}]}]}]""",
            )
            else -> Answer.data("[]")
        }
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private fun store(ledger: ResolvedDoseLedger = this.ledger, swr: SWRCoordinator = this.swr) = MedicationsStore(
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

    /** `missedAfter` of the history decides for the time that was entered. A server that does not know the question is not asked it. */
    @Test
    fun `the server says until when last evening's dose goes first in the form`() = onMain {
        val evening = Instant.parse("2026-12-23T22:00:00Z")
        val morning = evening.plusSeconds(8 * 3600)
        times = listOf("07:00", "23:00")
        // Entered at noon, long after both: five and three hours past the evening's dose.
        now = evening.plusSeconds(13 * 3600)
        val cases = listOf(
            Triple(true, 6L, listOf(evening, evening)), Triple(true, 4L, listOf(morning, evening)), Triple(false, 6L, listOf(morning, evening)),
        )
        for ((isAsked, hours, expected) in cases) {
            val features = DoseServer.ALL + listOfNotNull(DoseServer.EARLIER_SLOTS.takeIf { isAsked })
            MedicationCapabilities.record(MedicationCapabilities.flags(features.toList()), defaults)
            doses = DoseServer(slots = listOf(evening, morning), now = { now }, counts = Duration.ofHours(hours)).also { it.features = features }
            histories.clear()
            val store = store(ResolvedDoseLedger(folder.root.resolve("says-$isAsked-$hours.json"))).also { it.load(force = true) }
            val known = store.formDaySlots(store.lisinopril, day = now) as IntakeSlotAttribution.DaySlots.Known
            val meant = listOf(5L, 3L).map { IntakeSlotAttribution.meantSlot(evening.plusSeconds(it * 3600), known.slots)?.instant }
            assertEquals("asked $isAsked, $hours hours", expected, meant)
            assertEquals(listOf(if (isAsked) "true" else null), histories.distinct())
            store.clearOnLogout()
        }
    }

    @Test
    fun `a dose from before the medication was entered goes onto its slot`() = onMain {
        val noon = Instant.parse("2026-12-24T11:00:00Z")
        val evening = noon.plusSeconds(6 * 3600)
        times = listOf("12:00", "18:00")
        createdAt = "2026-12-24T15:00:00Z"
        now = noon.plusSeconds(4 * 3600 + 300)
        for (isAsked in listOf(true, false)) {
            val features = DoseServer.ALL + listOfNotNull(DoseServer.EARLIER_SLOTS.takeIf { isAsked })
            MedicationCapabilities.record(MedicationCapabilities.flags(features.toList()), defaults)
            doses = DoseServer(slots = listOf(evening), now = { now }, earlier = listOf(noon)).also { it.features = features }
            val store = store(ResolvedDoseLedger(folder.root.resolve("before-$isAsked.json"))).also { it.load(force = true) }
            val known = store.formDaySlots(store.lisinopril, day = now) as IntakeSlotAttribution.DaySlots.Known
            fun meant(at: Instant) = IntakeSlotAttribution.meantSlot(at, known.slots, createdAt = Instant.parse(createdAt))?.instant
            assertEquals("asked $isAsked", if (isAsked) noon else evening, meant(noon.plusSeconds(300)))
            assertEquals("after it was entered the next one", evening, meant(now))
            store.clearOnLogout()
        }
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

    /** The noon dose lies eleven hours back, the one of midnight ten minutes ahead. */
    @Test
    fun `shortly before midnight the button books the dose of the new day, as the form does`() = onMain {
        val midnight = Instant.parse("2026-12-24T23:00:00Z")
        val cases = listOf(
            Triple(listOf("00:00", "12:00"), listOf(-86_400L, -43_200L, 0L, 43_200L), midnight.minusSeconds(600)),
            Triple(listOf("00:25"), listOf(-84_900L, 1_500L), midnight.minusSeconds(540)),
        )
        for ((plan, offsets, at) in cases) {
            times = plan
            now = at
            val slots = offsets.map { midnight.plusSeconds(it) }
            val expected = slots.first { it >= midnight }
            doses = DoseServer(slots = slots, now = { now })
            if (plan.size == 2) doses.takenElsewhere(slots.first(), at = slots.first())
            val store = store(ResolvedDoseLedger(folder.root.resolve("before-${plan.size}.json"))).also { it.load(force = true) }
            val known = store.formDaySlots(store.lisinopril, day = now) as IntakeSlotAttribution.DaySlots.Known
            assertEquals("the form, $plan", expected, IntakeSlotAttribution.meantSlot(now, known.slots)?.instant)
            assertEquals("without a list, $plan", expected, ActiveMedicationsSection.resolveAdHocScheduledFor(store.lisinopril, now, berlin))
            val dose = checkNotNull(store.tapDose(store.lisinopril).recorded)
            assertEquals("the button, $plan", expected, dose.scheduledAt)
            assertEquals(WriteOutcome.Success, store.markIntakeQuick(dose.id, IntakeStatus.taken))
            assertEquals(now, doses.at(expected)?.takenAt)
            assertEquals("no row beside the slots", slots.size, doses.live.size)
            val before = slots.last { it < midnight }
            assertEquals("then the one of today", before, store.tapDose(store.lisinopril).named?.scheduledAt)
            now = now.plusSeconds(60)
            store.load(force = true)
            assertEquals("and after the next look", before, store.tapDose(store.lisinopril).named?.scheduledAt)
            assertTrue("it is not named as the next one", store.dueMedications.single { it.id == "med-1" }.nextDueAt != expected)
            store.clearOnLogout()
        }
    }

    /** A second tap out of doubt whether the first one counted. */
    @Test
    fun `within a quarter of an hour of a take the button asks before it books a dose more than an hour ahead`() = onMain {
        val morning = Instant.parse("2026-12-24T07:00:00Z")
        val noon = morning.plusSeconds(4 * 3600)
        times = listOf("08:00", "12:00")
        // How long after the take, whether the tap books, and when the take was entered.
        for ((after, books) in listOf(120L to false, 900L to false, 901L to true, 960L to true)) {
            now = morning.plusSeconds(after)
            doses = DoseServer(slots = listOf(morning, noon), now = { now })
            doses.takenElsewhere(morning, at = morning)
            val store = store(ResolvedDoseLedger(folder.root.resolve("again-$after.json"))).also { it.load(force = true) }
            val tap = store.tapDose(store.lisinopril)
            assertEquals("$after s after", noon, tap.named?.scheduledAt)
            assertEquals("$after s after", books, tap.recorded != null)
            store.clearOnLogout()
        }

        // Open before now, or an hour ahead at most: nothing to ask.
        now = morning.plusSeconds(600)
        for (next in listOf(morning.minusSeconds(1_800), now.plusSeconds(3_600))) {
            times = listOf(morning, next).sorted().map { it.atZone(berlin).toLocalTime().toString() }
            doses = DoseServer(slots = listOf(morning, next).sorted(), now = { now })
            doses.takenElsewhere(morning, at = morning)
            val store = store(ResolvedDoseLedger(folder.root.resolve("near-$next.json"))).also { it.load(force = true) }
            assertEquals("$next", next, store.tapDose(store.lisinopril).recorded?.scheduledAt)
            store.clearOnLogout()
        }
    }

    @Test
    fun `the quarter of an hour counts over the night too`() = onMain {
        namesNextDose = true
        val evening = Instant.parse("2026-12-23T21:00:00Z")
        val night = evening.plusSeconds(6 * 3600)
        val before = evening.minusSeconds(18 * 3600)
        times = listOf("04:00", "22:00")
        doses = DoseServer(slots = listOf(before, evening, night), now = { now })
        now = evening
        doses.takenElsewhere(before, at = before)
        val store = store().also { it.load(force = true) }
        assertEquals(WriteOutcome.Success, store.markIntakeQuick(checkNotNull(store.tapDose(store.lisinopril).recorded).id, IntakeStatus.taken))
        now = evening.plusSeconds(60)
        for (read in listOf(false, true)) {
            if (read) store.load(force = true)
            val tap = store.tapDose(store.lisinopril)
            assertTrue("$tap", tap is MedicationTapDose.Ask)
            assertEquals(night, tap.named?.scheduledAt)
        }
        now = evening.plusSeconds(960)
        assertEquals(night, store.tapDose(store.lisinopril).recorded?.scheduledAt)
    }

    @Test
    fun `a take that was taken back does not count for the quarter of an hour, without a connection either`() = onMain {
        val morning = Instant.parse("2026-12-24T07:00:00Z")
        times = listOf("08:00", "12:00")
        for (offline in listOf(false, true)) {
            now = morning
            isDown = false
            doses = DoseServer(slots = listOf(morning, morning.plusSeconds(4 * 3600)), now = { now })
            val store = store(ResolvedDoseLedger(folder.root.resolve("back-$offline.json"))).also { it.load(force = true) }
            isDown = offline
            val (_, undo) = store.markIntakeQuickReturningUndo(checkNotNull(store.tapDose(store.lisinopril).recorded).id, IntakeStatus.taken)
            now = morning.plusSeconds(60)
            assertTrue("offline $offline", store.tapDose(store.lisinopril) is MedicationTapDose.Ask)
            store.undoIntakeMark(checkNotNull(undo))
            now = morning.plusSeconds(120)
            assertEquals("offline $offline", morning, store.tapDose(store.lisinopril).recorded?.scheduledAt)
            store.clearOnLogout()
        }
    }

    /** On no slot, so nothing but the entry itself says that it was taken. */
    @Test
    fun `an extra dose counts for the quarter of an hour, without a connection too`() = onMain {
        val noon = Instant.parse("2026-12-24T11:00:00Z")
        times = listOf("12:00")
        for (offline in listOf(false, true)) {
            now = noon.minusSeconds(3 * 3600)
            isDown = false
            doses = DoseServer(slots = listOf(noon), now = { now })
            val store = store(ResolvedDoseLedger(folder.root.resolve("extra-$offline.json"))).also { it.load(force = true) }
            assertEquals(noon, store.tapDose(store.lisinopril).recorded?.scheduledAt)
            isDown = offline
            val outcome = store.logIntakeFree("med-1", takenAt = now, skipped = false, scheduledFor = null, extraDose = true)
            assertEquals(if (offline) WriteOutcome.Queued else WriteOutcome.Success, outcome)
            now = now.plusSeconds(60)
            store.load(force = true)
            assertTrue("offline $offline", store.tapDose(store.lisinopril) is MedicationTapDose.Ask)
            now = now.plusSeconds(900)
            assertEquals("offline $offline", noon, store.tapDose(store.lisinopril).recorded?.scheduledAt)
            store.clearOnLogout()
        }
    }

    @Test
    fun `an extra dose that still waits counts after a restart too`() = onMain {
        val noon = Instant.parse("2026-12-24T11:00:00Z")
        times = listOf("12:00")
        now = noon.minusSeconds(3 * 3600)
        doses = DoseServer(slots = listOf(noon), now = { now })
        store().also { it.load(force = true) }.let {
            isDown = true
            assertEquals(WriteOutcome.Queued, it.logIntakeFree("med-1", takenAt = now, skipped = false, scheduledFor = null, extraDose = true))
        }
        now = now.plusSeconds(60)
        val restarted = store().also { it.load(force = true) }
        assertTrue(restarted.tapDose(restarted.lisinopril) is MedicationTapDose.Ask)
        now = now.plusSeconds(900)
        assertEquals(noon, restarted.tapDose(restarted.lisinopril).recorded?.scheduledAt)
    }

    /** The stored list still had the dose as taken, and the next look showed that one first. */
    @Test
    fun `after an undo the stored list has the dose as open too`() = onMain {
        val store = store().also { it.load(force = true) }
        val (_, undo) = store.markIntakeQuickReturningUndo(store.todayIntakes.single { it.scheduledAt == late }.id, IntakeStatus.taken)
        swr.drainPendingWrites()
        isDown = true
        store.undoIntakeMark(checkNotNull(undo))
        swr.drainPendingWrites()
        val restarted = store(swr = SWRCoordinator(shelf, Online)).also { it.load(force = true) }
        assertEquals(IntakeStatus.pending, restarted.todayIntakes.single { it.scheduledAt == late }.status)
        assertEquals("the medications are still there", listOf("med-1"), restarted.medications.map { it.id })
    }

    /** The app lays its notes over the list with every change of it, also while the undo waits for a connection. */
    @Test
    fun `a dose that is taken back without a connection does not come back as taken`() = onMain {
        for (takenOffline in listOf(true, false)) {
            isDown = false
            doses = DoseServer(slots = listOf(late, tonight), now = { now })
            val store = store(ResolvedDoseLedger(folder.root.resolve("undo-$takenOffline.json"))).also { it.load(force = true) }
            isDown = takenOffline
            val (_, undo) = store.markIntakeQuickReturningUndo(store.todayIntakes.single { it.scheduledAt == late }.id, IntakeStatus.taken)
            isDown = true
            store.onIntakesDidChange = { store.foldResolvedDoseLedger() }
            store.undoIntakeMark(checkNotNull(undo))
            store.onIntakesDidChange = null
            assertEquals("offline $takenOffline", late, store.tapDose(store.lisinopril).recorded?.scheduledAt)
            assertTrue("offline $takenOffline", store.settledDoses().isEmpty())
            swr.drainPendingWrites()
            swr.invalidateAll()
        }
    }

    @Test
    fun `a dose whose row is gone is not said to be booked`() = onMain {
        val store = store().also { it.load(force = true) }
        val id = store.todayIntakes.single { it.scheduledAt == late }.id
        store.todayIntakes = emptyList()
        val outcome = store.markIntakeQuick(id, IntakeStatus.taken)
        assertTrue("$outcome", outcome is WriteOutcome.Failed)
        assertNull(doses.at(late)?.takenAt)
    }

    /** An older server lists the whole day, also what lay before the medication was entered. */
    @Test
    fun `entered at 13 00 the button means the dose of 18 00, as the form does`() = onMain {
        val morning = Instant.parse("2026-12-24T07:00:00Z")
        val evening = morning.plusSeconds(10 * 3600)
        createdAt = "2026-12-24T12:00:00Z"
        times = listOf("08:00", "18:00")
        now = Instant.parse("2026-12-24T12:05:00Z")
        doses = DoseServer(slots = listOf(morning, evening), now = { now })
        val store = store().also { it.load(force = true) }
        val known = store.formDaySlots(store.lisinopril, day = now) as IntakeSlotAttribution.DaySlots.Known
        assertEquals("the form", evening, IntakeSlotAttribution.meantSlot(now, known.slots, store.lisinopril.createdAt)?.instant)
        assertEquals("the button", evening, store.tapDose(store.lisinopril).recorded?.scheduledAt)
        val alone = ActiveMedicationsSection.resolveAdHocScheduledFor(store.lisinopril, now, berlin)
        assertEquals("without a list", evening, alone)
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

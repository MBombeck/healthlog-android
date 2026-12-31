package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.IntakeFormWrite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.slotAt
import dev.healthlog.android.repositories.MedicationsRepository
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A dose that comes every few days or weekly stays open for days (`dose-status.ts`: until five days after its time).
 * Today's list does not carry it, only the medication names it with `nextDueAt`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverdueForDaysTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private data class Case(val time: String, val plan: String, val every: Long, val after: Duration, val phone: ZoneId) {
        val due: Instant = Instant.parse(if (time == "08:00") "2026-12-07T07:00:00Z" else "2026-12-07T22:30:00Z")
    }

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val berlin = ZoneId.of("Europe/Berlin")
    private val weekly = """"daysOfWeek":"1""""
    private val rolling = """"rollingIntervalDays":7"""
    private var now: Instant = Instant.EPOCH
    private var doses = DoseServer(slots = emptyList(), now = { now })
    private var case = Case("08:00", weekly, 7, Duration.ofDays(2), berlin)
    private var isDown = false

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val world by lazy { World(server) }
    private val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), it) }

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        server.answer = ::answer
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    /** `next-dose.ts`: the earliest dose that is still open, else the first to come. */
    private fun answer(request: RecordedRequest): Answer {
        if (isDown) return Answer(503)
        val url = request.url
        val reply = doses.answer(request.method, url.encodedPath, url.queryParameterNames.associateWith { url.queryParameter(it) }, request.body?.utf8().orEmpty())
        if (reply != null) return Answer(reply.status, reply.body)
        if (url.encodedPath != "/api/medications") return Answer.data("[]")
        val next = doses.live.filter { it.scheduledFor in doses.slots && !it.holdsAnswer }.map { it.scheduledFor }.sorted().firstOrNull { now < it + openFor }
        val taken = doses.live.mapNotNull { it.takenAt }.maxOrNull()
        return Answer.data(
            """[{"id":"med-1","name":"Semaglutide","dose":"1 mg","active":true,"createdAt":"2026-01-01T00:00:00Z",""" +
                """"nextDueAt":${next?.let { "\"$it\"" }},"nextDueOverdue":${next != null && now > next + Duration.ofDays(1)},""" +
                """"lastTakenAt":${taken?.let { "\"$it\"" } ?: "\"${case.due - Duration.ofDays(case.every)}\""},""" +
                """"schedules":[{"windowStart":"${case.time}",${case.plan},"timesOfDay":["${case.time}"]}]}]""",
        )
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun open(case: Case): MedicationsStore {
        this.case = case
        isDown = false
        advance(case.due + case.after)
        doses = DoseServer(slots = listOf(case.due, case.due + Duration.ofDays(case.every)), now = { now }, counts = openFor)
        val swr = SWRCoordinator(SWRCache.makeInMemory(context), Online)
        val ledger = ResolvedDoseLedger(folder.newFile().also { it.delete() })
        return MedicationsStore(MedicationsRepository(world.api, world.outbox, swr, ledger, defaults), swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults)
            .also { it.profileTimeZoneProvider = { berlin } }
            .also { it.load(force = true) }
    }

    private fun advance(to: Instant) {
        now = to
        HLClock.hold(to, case.phone)
    }

    private val MedicationsStore.medication: Medication get() = medications.single()

    /** 08:00 and 23:30, the latter ten past midnight as well; at home and on a phone twelve hours ahead or nine behind. */
    private val cases = listOf(weekly, rolling).flatMap { plan ->
        listOf("08:00", "23:30").flatMap { time ->
            listOf(Duration.ofHours(24).plusMinutes(40), Duration.ofDays(2), Duration.ofDays(4), Duration.ofDays(5).minusMinutes(20)).flatMap { after ->
                listOf(berlin, ZoneId.of("Pacific/Auckland"), ZoneId.of("America/Los_Angeles")).map { Case(time, plan, 7, after, it) }
            }
        }
    }

    @Test
    fun `a dose that has been due for days is the one a tap records, and then it is done`() = onMain {
        for (case in cases) for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) {
            val store = open(case)
            val meant = store.tapDose(store.medication).recorded
            assertEquals("$case", case.due, meant?.slotAt)
            assertEquals("$case", WriteOutcome.Success, store.markIntakeQuick(checkNotNull(meant).id, status))
            assertEquals("$case", if (status == IntakeStatus.taken) now else null, doses.at(case.due)?.takenAt)
            assertEquals("$case", status == IntakeStatus.skipped, doses.at(case.due)?.skipped)
            assertEquals("no dose beside the plan, $case", 2, doses.live.size)
            assertNotEquals("$case", case.due, store.tapDose(store.medication).named?.slotAt)
            advance(now.plusSeconds(60))
            store.load(force = true)
            assertNotEquals("$case", case.due, store.tapDose(store.medication).named?.slotAt)
            store.clearOnLogout()
        }
    }

    @Test
    fun `once the server counts it as missed no tap means it`() = onMain {
        for (case in cases.map { it.copy(after = Duration.ofDays(5).plusMinutes(20)) }.distinct()) {
            val store = open(case)
            assertNotEquals("$case", case.due, store.tapDose(store.medication).named?.slotAt)
            store.clearOnLogout()
        }
    }

    @Test
    fun `taken back it is open again`() = onMain {
        val store = open(case.copy(after = Duration.ofDays(4)))
        val (_, undo) = store.markIntakeQuickReturningUndo(checkNotNull(store.tapDose(store.medication).recorded).id, IntakeStatus.taken)
        store.undoIntakeMark(checkNotNull(undo))
        assertNull(doses.at(case.due)?.takenAt)
        store.load(force = true)
        assertEquals(case.due, store.tapDose(store.medication).recorded?.slotAt)
    }

    @Test
    fun `without a connection the queue holds its slot`() = onMain {
        val store = open(case.copy(after = Duration.ofDays(4)))
        isDown = true
        val tapped = checkNotNull(store.tapDose(store.medication).recorded).id
        // The second tap lands on the button of the first, and is no second dose.
        repeat(2) { assertEquals(WriteOutcome.Queued, store.markIntakeQuick(tapped, IntakeStatus.taken)) }
        assertNotEquals(case.due, store.tapDose(store.medication).named?.slotAt)
        val waiting = world.outbox.snapshot().single().payload.utf8()
        assertEquals(waiting, true, "2026-12-07T07:00:00" in waiting)
    }

    private suspend fun MedicationsStore.takeInTheForm() {
        val known = formDaySlots(medication, day = now) as IntakeSlotAttribution.DaySlots.Known
        val reach = IntakeSlotAttribution.DaySlots.Known(IntakeSlotAttribution.inReach(known.slots, takenAt = now, Calendar(berlin)))
        val write = IntakeFormWrite(IntakeSlotAttribution.resolve(now, reach, skipped = false, countNear = true), now, skipped = false, dose = "", configuredDose = "")
        logIntakeFree("med-1", write.takenAt, write.skipped, write.scheduledFor, forceSlotInstant = write.forceSlotInstant, extraDose = write.extraDose)
    }

    /** Skipped in the morning, taken in the evening after all: neither the slot nor the take itself is open then. */
    @Test
    fun `skipped and then taken it is not open, with a connection or without`() = onMain {
        for (plan in listOf(weekly, rolling)) for (days in listOf(0L, 2L)) for (offlineFrom in 0..2) {
            val name = "$plan, $days days late, offline from step $offlineFrom"
            val store = open(case.copy(plan = plan, after = Duration.ofDays(days).plusHours(1)))
            fun assertDone(step: String) {
                val shown = store.dueMedications.single()
                assertTrue("$name, $step: ${shown.nextDueAt}", checkNotNull(shown.nextDueAt) > now)
                assertNotEquals("$name, $step", true, shown.nextDueOverdue)
                assertNull("$name, $step", store.tapDose(store.medication).recorded)
            }
            isDown = offlineFrom == 0
            store.markIntakeQuick(checkNotNull(store.tapDose(store.medication).recorded).id, IntakeStatus.skipped)
            store.load(force = true)
            assertDone("skipped")
            advance(now + Duration.ofHours(11))
            isDown = offlineFrom <= 1
            store.takeInTheForm()
            assertDone("taken")
            store.load(force = true)
            assertDone("read again")
            advance(now + Duration.ofHours(26))
            assertDone("the evening after")
            store.clearOnLogout()
        }
    }

    /** The list on hand is from last week. What became of that dose nobody knows, and this week's is due. */
    @Test
    fun `an old answer does not outlive the next dose of the plan`() = onMain {
        val store = open(case.copy(after = Duration.ofDays(4)))
        isDown = true
        advance(case.due + Duration.ofDays(9))
        assertNotEquals(case.due, store.tapDose(store.medication).named?.slotAt)
    }

    /** `missedAfter` of the card's dose ends it on a phone that hears nothing any more; a rolling plan has no next dose that would. */
    @Test
    fun `an old answer ends when the server said it would`() = onMain {
        val store = open(case.copy(plan = rolling, after = Duration.ofDays(4)))
        isDown = true
        val dose = ComplianceCurrentDose(targetAt = case.due, state = "overdue", missedAfter = case.due + openFor)
        store.complianceCardSnapshots = mapOf("med-1" to MedicationsStore.ComplianceCardSnapshot(rate7 = null, rate30 = null, currentDose = dose))
        assertEquals(case.due, store.tapDose(store.medication).recorded?.slotAt)
        advance(case.due + openFor)
        assertNotEquals(case.due, store.tapDose(store.medication).named?.slotAt)
    }

    @Test
    fun `the form counts a dose for it as well`() = onMain {
        for (case in cases) for (isSkip in listOf(false, true)) {
            val store = open(case)
            val known = store.formDaySlots(store.medication, day = now) as IntakeSlotAttribution.DaySlots.Known
            val reach = IntakeSlotAttribution.DaySlots.Known(IntakeSlotAttribution.inReach(known.slots, takenAt = now, Calendar(berlin)))
            val attribution = IntakeSlotAttribution.resolve(now, reach, skipped = isSkip, countNear = true)
            val write = IntakeFormWrite(attribution, now, skipped = isSkip, dose = "", configuredDose = "")
            assertEquals("$case", case.due, write.scheduledFor ?: write.forceSlotInstant)
            assertEquals("$case", false, write.extraDose)
            // The day before it was due it is not meant.
            val before = IntakeSlotAttribution.inReach(known.slots, takenAt = case.due - Duration.ofDays(1), Calendar(berlin))
            assertEquals("$case", emptyList<Any>(), before)
            store.clearOnLogout()
        }
    }

    /** 1.51 answers 422 to a pin on the open dose of a rolling plan and books the one that names it. */
    @Test
    fun `the form names the slot of a rolling plan, and pins that of a weekly one`() = onMain {
        for ((plan, key) in listOf(rolling to "scheduledFor", weekly to "forceSlotInstant")) {
            val store = open(case.copy(plan = plan, after = Duration.ofDays(4)))
            assertEquals(WriteOutcome.Success, store.logIntakeFree("med-1", takenAt = now, skipped = false, forceSlotInstant = case.due))
            val sent = checkNotNull(server.requests.last { it.method == "POST" }.body).utf8()
            assertEquals(sent, listOf(key), listOf("scheduledFor", "forceSlotInstant").filter { "\"$it\":\"2026-12-07T07:00:00" in sent })
            assertEquals(now, doses.at(case.due)?.takenAt)
            store.clearOnLogout()
        }
    }

    @Test
    fun `the start page keeps the hint of the server and counts the dose as open`() = onMain {
        val hint = DailyPriorityItem(
            kind = "dose_window", itemKey = "dose", title = "Overdue", body = null, status = "warning",
            actions = listOf(DailyPriorityItem.Action(labelKey = "daily.action.logDose", intent = "dose.log", href = "/medications?highlight=med-1")),
            moduleKey = "medications",
        )
        for (case in cases) {
            val store = open(case)
            assertEquals("$case", listOf(hint), MedicationDigestFilter.visible(listOf(hint), store.todayState))
            store.markIntakeQuick(checkNotNull(store.tapDose(store.medication).recorded).id, IntakeStatus.taken)
            assertEquals("$case", emptyList<Any>(), MedicationDigestFilter.visible(listOf(hint), store.todayState))
            store.clearOnLogout()
        }
    }

    private companion object {
        val openFor: Duration = Duration.ofDays(5)
    }
}

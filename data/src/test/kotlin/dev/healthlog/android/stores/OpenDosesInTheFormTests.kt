package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.IntakeFormWrite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The form asks the server which doses are still open, also those of days ago and of a plan counted from the last
 * dose. It offered neither, filed the take as an extra dose, and the dose was asked for again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OpenDosesInTheFormTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val berlin = ZoneId.of("Europe/Berlin")

    /** "8 09:00" is 09:00 on 8 July 2026, a Wednesday. */
    private fun at(clock: String): Instant {
        val (day, time) = clock.split(" ")
        return LocalDate.of(2026, 7, day.toInt()).atTime(LocalTime.parse(time)).atZone(berlin).toInstant()
    }

    private val weekly = """{"windowStart":"09:00","timesOfDay":["09:00"],"rollingIntervalDays":7}"""
    private val wednesdays = """{"windowStart":"09:00","timesOfDay":["09:00"],"daysOfWeek":"3"}"""
    private fun daily(time: String) = """{"windowStart":"$time","timesOfDay":["$time"]}"""

    /** Without [open] the server is one that does not say which doses are open. */
    private inner class Case(
        val plans: List<String>, val now: String, val rows: Map<String, String> = emptyMap(), val open: Map<String, String>? = emptyMap(), val expected: String,
    )

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    /** What the form sends for a dose taken now. */
    private suspend fun sent(case: Case): String {
        val now = at(case.now)
        HLClock.hold(now, berlin)
        val writes = CopyOnWriteArrayList<String>()
        fun time(clock: String) = clock.substringAfter(" ")
        server.answer = { request ->
            val path = request.url.encodedPath
            if (request.method != "GET") writes += request.body?.utf8().orEmpty()
            when {
                path.endsWith("/dose-history") -> {
                    val rows = case.rows.entries.joinToString(",") { (slot, state) -> """{"kind":"slot","at":"${at(slot)}","timeOfDay":"${time(slot)}","status":"upcoming","state":"$state"}""" }
                    val open = case.open?.entries?.joinToString(",", ""","openDoses":[""", "]") { (slot, end) -> """{"at":"${at(slot)}","timeOfDay":"${time(slot)}","missedAfter":"${at(end)}","slotDose":null}""" }.orEmpty()
                    Answer.data("""{"from":"$now","to":"$now","rows":[$rows],"earlierSlots":[]$open}""")
                }
                path == "/api/medications" -> Answer.data("""[{"id":"med-1","name":"Example","dose":"1","active":true,"createdAt":"2026-07-01T00:00:00Z","schedules":[${case.plans.joinToString(",")}]}]""")
                request.method != "GET" -> Answer(503)
                else -> Answer.data("[]")
            }
        }
        val world = World(server)
        val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), it) }
        val swr = SWRCoordinator(SWRCache.makeInMemory(context), Online)
        val ledger = ResolvedDoseLedger(folder.newFolder().resolve("ledger.json"))
        val store = MedicationsStore(MedicationsRepository(world.api, world.outbox, swr, ledger, defaults), swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults)
            .also { it.profileTimeZoneProvider = { berlin } }
        store.load(force = true)
        writes.clear()
        val known = store.formDaySlots(store.medications.single(), day = now) as IntakeSlotAttribution.DaySlots.Known
        val reach = IntakeSlotAttribution.inReach(known.slots, now, Calendar(berlin))
        val write = IntakeFormWrite(IntakeSlotAttribution.resolve(now, IntakeSlotAttribution.DaySlots.Known(reach), skipped = false, countNear = true), now, skipped = false, dose = "1", configuredDose = "1")
        store.logIntakeFree("med-1", write.takenAt, skipped = false, scheduledFor = write.scheduledFor, forceSlotInstant = write.forceSlotInstant, extraDose = write.extraDose)
        store.clearOnLogout()
        val body = writes.first()
        val field = listOf("scheduledFor", "forceSlotInstant").firstOrNull { it in body } ?: return if (""""extraDose":true""" in body) "extra" else body
        val slot = Instant.parse(body.substringAfter(""""$field":"""").substringBefore('"')).atZone(berlin)
        return "$field ${slot.dayOfMonth} ${slot.toLocalTime()}"
    }

    private fun check(vararg cases: Case) = runBlocking {
        withContext(Dispatchers.Main) { for (case in cases) assertEquals("${case.plans} at ${case.now}", case.expected, sent(case)) }
    }

    @Test
    fun `the open dose of the one plan counted from the last dose goes out by its name, however far ahead or back`() {
        val open = mapOf("8 09:00" to "13 09:00")
        check(
            Case(listOf(weekly), "8 09:10", open = open, expected = "scheduledFor 8 09:00"),
            Case(listOf(weekly), "8 08:20", open = open, expected = "scheduledFor 8 09:00"),
            Case(listOf(weekly), "8 04:00", open = open, expected = "scheduledFor 8 09:00"),
            Case(listOf(weekly), "9 13:00", open = open, expected = "scheduledFor 8 09:00"),
        )
    }

    @Test
    fun `a dose of days ago is offered until it is missed, and no longer`() = check(
        Case(listOf(wednesdays), "9 13:00", open = mapOf("8 09:00" to "13 09:00"), expected = "forceSlotInstant 8 09:00"),
        Case(listOf(wednesdays), "13 08:59", open = mapOf("8 09:00" to "13 09:00"), expected = "forceSlotInstant 8 09:00"),
        Case(listOf(wednesdays), "13 09:01", open = mapOf("8 09:00" to "13 09:00"), expected = "extra"),
        Case(listOf(weekly), "8 14:00", open = mapOf("8 09:00" to "8 13:00"), expected = "extra"),
    )

    @Test
    fun `beside another plan the open dose is offered, and a nearer one of the day goes first`() {
        val owed = mapOf("8 09:00" to "13 09:00")
        check(
            Case(listOf(weekly, daily("20:00")), "8 09:10", mapOf("8 09:00" to "due", "8 20:00" to "upcoming"), owed, "scheduledFor 8 09:00"),
            Case(listOf(weekly, daily("20:00")), "9 13:00", mapOf("8 20:00" to "taken", "9 20:00" to "upcoming"), owed, "scheduledFor 8 09:00"),
            Case(listOf(weekly, daily("08:00")), "8 09:10", mapOf("8 08:00" to "taken", "8 09:00" to "due"), owed, "scheduledFor 8 09:00"),
            Case(listOf(weekly, daily("08:00")), "9 06:30", mapOf("9 08:00" to "upcoming"), owed, "forceSlotInstant 9 08:00"),
            Case(listOf(weekly, daily("08:00")), "9 05:30", mapOf("9 08:00" to "upcoming"), owed, "scheduledFor 8 09:00"),
        )
    }

    @Test
    fun `a dose that stands on a row and among the open ones is one dose, and an answered row is none`() = check(
        Case(listOf(daily("08:00")), "8 08:10", mapOf("8 08:00" to "due"), mapOf("8 08:00" to "8 12:00"), "scheduledFor 8 08:00"),
        Case(listOf(daily("08:00")), "8 08:10", mapOf("8 08:00" to "taken"), mapOf("8 08:00" to "8 12:00"), "extra"),
    )

    @Test
    fun `an older server says nothing, and the rows of the day count alone`() = check(
        Case(listOf(wednesdays), "9 13:00", open = null, expected = "extra"),
        Case(listOf(daily("08:00")), "8 09:30", mapOf("8 08:00" to "overdue"), null, "forceSlotInstant 8 08:00"),
    )
}

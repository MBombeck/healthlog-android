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
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.recordFromReminder
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * More than an hour and up to six ahead the server counts a take for its dose only when it is pinned. Every way a
 * dose goes out says so, with a connection and from the queue. The notification is in `DoseActionsTest` as well.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EarlyTakePinTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val berlin = ZoneId.of("Europe/Berlin")
    private val slot: Instant = Instant.parse("2026-12-23T13:00:00Z")
    private var now: Instant = slot
        set(value) {
            field = value
            HLClock.hold(value, berlin)
        }
    private var doses = DoseServer(slots = listOf(slot), now = { now })
    private var isDown = false
    private val writes = CopyOnWriteArrayList<Pair<String, String>>()

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val world by lazy { World(server) }
    private val swr by lazy { SWRCoordinator(SWRCache.makeInMemory(context), Online) }
    private val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), it) }

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        now = slot
        server.answer = ::answer
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    private fun answer(request: RecordedRequest): Answer {
        if (isDown) return Answer(503)
        val url = request.url
        val body = request.body?.utf8().orEmpty()
        if (request.method != "GET") writes += url.encodedPath to body
        val reply = doses.answer(request.method, url.encodedPath, url.queryParameterNames.associateWith { url.queryParameter(it) }, body)
        return when {
            reply != null -> Answer(reply.status, reply.body)
            url.encodedPath == "/api/medications" -> Answer.data(
                """[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"createdAt":"2026-01-01T00:00:00Z","schedules":[{"windowStart":"14:00","timesOfDay":["14:00"]$window}]}]""",
            )
            else -> Answer.data("[]")
        }
    }

    /** The person's own window for the dose, as the list of medications names it. */
    private var window = ""
    private var opens: Duration = Duration.ofHours(1)

    private class Way(val name: String, val isSingleRoute: Boolean = false, val take: suspend (MedicationsStore, MedicationsRepository) -> Unit)

    private val ways = listOf(
        Way("the card, on its row") { store, _ -> store.markIntakeQuick(store.todayIntakes.single().id, IntakeStatus.taken) },
        Way("the card, without a row") { store, _ -> store.markIntakeQuick(MedicationIntake.synthesizedPlaceholderID("med-1", slot), IntakeStatus.taken) },
        Way("a reminder") { _, repo ->
            try {
                repo.recordFromReminder("med-1", scheduledFor = slot, status = IntakeStatus.taken)
            } catch (error: HLError) {
                // It waits.
                assertTrue("$error", isDown && error.shouldPersistToOutbox)
            }
        },
        Way("the form", isSingleRoute = true) { store, _ ->
            val open = IntakeSlotAttribution.DaySlot(slot, TimeOfDay(14, 0))
            val reach = IntakeSlotAttribution.inReach(listOf(open), now, Calendar(berlin))
            val form = IntakeSlotAttribution.resolve(now, IntakeSlotAttribution.DaySlots.Known(reach), skipped = false, countNear = true)
            val write = IntakeFormWrite(form, now, skipped = false, dose = "10 mg", configuredDose = "10 mg")
            store.logIntakeFree(
                "med-1", write.takenAt, skipped = false, scheduledFor = write.scheduledFor, forceSlotInstant = write.forceSlotInstant, extraDose = write.extraDose,
            )
        },
    )

    /** Takes the dose [minutes] before its time and answers what was sent. */
    private suspend fun send(way: Way, minutes: Long, offline: Boolean): Pair<String, String> {
        now = slot.minusSeconds(minutes * 60)
        doses = DoseServer(slots = listOf(slot), opens = opens, now = { now })
        val ledger = ResolvedDoseLedger(folder.newFolder().resolve("ledger.json"))
        val repo = MedicationsRepository(world.api, world.outbox, swr, ledger, defaults)
        val store = MedicationsStore(repo, swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults).also { it.profileTimeZoneProvider = { berlin } }
        store.load(force = true)
        writes.clear()
        isDown = offline
        way.take(store, repo)
        if (offline) {
            assertEquals("${way.name} waits", 1, world.outbox.snapshot().size)
            isDown = false
            now = now.plusSeconds(300)
            OutboxReplayService(outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {}).runOnce()
        }
        assertEquals("${way.name} is sent", 0, world.outbox.snapshot().size)
        store.clearOnLogout()
        return writes.single()
    }

    @Test
    fun `up to six hours ahead every way pins the dose`() = onMain {
        val pin = """"forceSlotInstant":"$slot""""
        for (way in ways) for (offline in listOf(false, true)) for (minutes in listOf(61L, 180L, 360L)) {
            val what = "${way.name}, $minutes minutes ahead, offline $offline"
            val (path, body) = send(way, minutes, offline)
            assertEquals(what, if (way.isSingleRoute) "/api/medications/med-1/intake" else "/api/medications/intake/bulk", path)
            assertTrue("$what: $body", pin in body)
            // The bulk route names the slot beside the pin, and the pin decides.
            if (way.isSingleRoute) assertFalse("$what: $body", "scheduledFor" in body)
            assertEquals(what, slot.minusSeconds(minutes * 60), doses.at(slot)?.takenAt)
            assertEquals("$what: one dose", 1, doses.live.size)
        }
    }

    @Test
    fun `an hour ahead the slot is named, and beyond six hours it is an extra dose`() = onMain {
        for (way in ways) for (offline in listOf(false, true)) {
            val what = "${way.name}, offline $offline"
            val (_, near) = send(way, minutes = 60, offline)
            assertTrue("$what: $near", """"scheduledFor":"$slot"""" in near && "forceSlotInstant" !in near)
            val (path, far) = send(way, minutes = 361, offline)
            assertEquals(what, "/api/medications/med-1/intake", path)
            assertTrue("$what: $far", """"extraDose":true""" in far && "scheduledFor" !in far && "forceSlotInstant" !in far)
        }
    }

    /**
     * A quarter of an hour before the dose: half an hour ahead the name alone would file an extra dose. Only whoever
     * has the list knows the window, so the notification is in `DoseActionsTest`.
     */
    @Test
    fun `with a window of its own every way pins the dose before it opens, and names it from then on`() = onMain {
        window = ""","doseWindows":[{"timeOfDay":"14:00","start":"13:45","end":"14:30"}]"""
        opens = Duration.ofMinutes(15)
        for (way in ways.filter { it.name != "a reminder" }) for (offline in listOf(false, true)) for (minutes in listOf(30L, 16L, 15L, 5L)) {
            val what = "${way.name}, $minutes minutes ahead, offline $offline"
            val (_, body) = send(way, minutes, offline)
            assertEquals("$what: $body", minutes > 15, "forceSlotInstant" in body)
            assertEquals(what, slot.minusSeconds(minutes * 60), doses.at(slot)?.takenAt)
            assertEquals("$what: one dose", 1, doses.live.size)
        }
    }

    /** Up to 1.50 the history shows the slot of a dose pinned in its own minute as missed. */
    @Test
    fun `a dose taken in the minute of its slot is named and never pinned`() = onMain {
        for (seconds in listOf(0L, 40L)) {
            now = slot.plusSeconds(seconds)
            val pinned = listOf<Pair<String, suspend (MedicationsStore, MedicationsRepository) -> Unit>>(
                "a reminder of another zone" to { _, repo ->
                    repo.recordFromReminder("med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = now, forceSlotInstant = slot)
                },
                "by hand" to { store, _ -> store.logIntakeFree("med-1", now, skipped = false, forceSlotInstant = slot) },
                "an extra dose put on the slot" to { store, _ ->
                    doses.takenBeside(now)
                    val row = doses.live.single { it.takenAt != null }
                    store.pinIntakeToSlot("med-1", row.id, slot, SeenIntake(scheduledFor = row.scheduledFor, takenAt = row.takenAt))
                },
            )
            for ((what, take) in pinned) {
                doses = DoseServer(slots = listOf(slot), now = { now })
                val repo = MedicationsRepository(world.api, world.outbox, swr, ResolvedDoseLedger(folder.newFolder().resolve("ledger.json")), defaults)
                writes.clear()
                take(MedicationsStore(repo, swr, capabilityDefaults = defaults), repo)
                val body = writes.single().second
                assertTrue("$what, $seconds s: $body", """"scheduledFor":"$slot"""" in body && "forceSlotInstant" !in body)
            }
        }
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }
}

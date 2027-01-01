package dev.healthlog.android.services

import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.ResolvedSlotsRoute
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.stores.connectLocalReminders
import dev.healthlog.android.stores.markIntakeQuickReturningUndo
import dev.healthlog.android.stores.refreshForReminders
import dev.healthlog.android.stores.synthesizedPlaceholderID
import dev.healthlog.android.stores.tapDose
import dev.healthlog.android.stores.undoIntakeMark
import dev.healthlog.android.testing.letGoOfMainThread
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tomorrow's dose of 05:00, taken at half past eleven tonight: from the button to the alarm the phone has set. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = ReminderTestApplication::class)
class EarlyDoseReminderTest {
    @get:Rule
    val world = ReminderTestWorld()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val server = MockWebServer()
    private val today by lazy { world.at("2026-12-23T05:00") }
    private val tomorrow by lazy { world.at("2026-12-24T05:00") }
    private val doses by lazy { DoseServer(slots = listOf(today, tomorrow, world.at("2026-12-25T05:00")), now = { HLClock.now() }) }
    private val outbox by lazy { OutboxStore.makeInMemory(world.context, PlainOutboxPayloads()) }
    private val cache by lazy { SWRCache.makeInMemory(world.context) }

    @Volatile
    private var isDown = false

    @Before
    fun start() {
        Dispatchers.setMain(main)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val (status, body) = answer(request)
                return MockResponse.Builder().code(status).setHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        world.now("2026-12-23T05:05")
        doses.takenElsewhere(today, at = HLClock.now())
        world.now("2026-12-23T23:30")
    }

    @After
    fun stop() {
        letGoOfMainThread()
        server.close()
        main.close()
    }

    private fun answer(request: RecordedRequest): Pair<Int, String> {
        if (isDown) return 503 to ""
        val url = request.url
        doses.answer(request.method, url.encodedPath, url.queryParameterNames.associateWith { url.queryParameter(it) }, request.body?.utf8().orEmpty())
            ?.let { return it.status to it.body }
        val data = when (url.encodedPath) {
            "/api/medications" -> {
                val next = doses.live.filter { it.scheduledFor > HLClock.now() && !it.holdsAnswer }.minOf { it.scheduledFor }
                """[{"id":"med-1","name":"Secretin","dose":"10 mg","active":true,"createdAt":"2026-01-01T00:00:00Z","nextDueAt":"$next","schedules":[{"windowStart":"05:00","windowEnd":"06:00","timesOfDay":["05:00"],"rrule":"FREQ=DAILY"}]}]"""
            }
            "/api/medications/resolved-slots" ->
                doses.live.joinToString(",", """{"medications":[{"medicationId":"med-1","slots":[""", "]}]}") {
                    """{"slotInstant":"${it.scheduledFor}","state":"${if (it.skipped) "skipped" else if (it.takenAt != null) "taken" else "upcoming"}"}"""
                }
            else -> "{}"
        }
        return 200 to """{"data":$data,"error":null}"""
    }

    /** The app, as a new process finds what the last one left on the phone. */
    private fun app(): AppContainer {
        val keychain = InMemoryKeychain(
            mapOf(KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1", KeychainKey.userID to "user-1"),
        )
        val defaults = InMemoryUserDefaults()
        MedicationCapabilities.record(MedicationCapabilities.flags(DoseServer.ALL.toList()), defaults)
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        return AppContainer(
            environment = AppEnvironment.resolve(keychain), keychain = keychain, defaults = defaults, networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { outbox }, openCache = { cache }, webAuthenticationDriver = null, filesDirectory = world.closed,
        ).also {
            it.connectLocalReminders(world.process())
            it.activateStoredSession()
        }
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun AppContainer.settle() = checkNotNull(localReminders).settle()

    private fun ringsTomorrow(): Boolean = "2026-12-24T05:00" in world.set

    /** After a restart of the phone the alarms are made from the files alone. */
    private fun assertRings(what: String, rings: Boolean) {
        assertEquals(what, rings, ringsTomorrow())
        world.restart()
        world.process().rearm(Cause.boot)
        assertEquals("$what, after a restart", rings, ringsTomorrow())
        assertTrue("the day after rings in any case", "2026-12-25T05:00" in world.set)
    }

    private suspend fun AppContainer.takeTomorrows() = medicationsStore.run {
        val dose = tapDose(medications.single()) as MedicationTapDose.Dose
        assertEquals(tomorrow, dose.intake.scheduledAt)
        markIntakeQuickReturningUndo(dose.intake.id, IntakeStatus.taken)
    }

    @Test
    fun `taken early it does not ring in the morning, also when it was taken elsewhere`() = onMain {
        val app = app()
        app.refreshForReminders()
        assertRings("open", true)
        assertEquals(WriteOutcome.Success, app.takeTomorrows().first)
        app.settle()
        assertRings("taken", false)
        world.now("2026-12-23T23:40")
        app.refreshForReminders()
        assertRings("the list of today is read again and does not name it", false)

        doses.deletedElsewhere(checkNotNull(doses.at(tomorrow)).id)
        world.now("2026-12-23T23:50")
        app.refreshForReminders()
        assertRings("deleted on the web", true)
        doses.takenElsewhere(tomorrow, at = HLClock.now())
        world.now("2026-12-23T23:56")
        app.refreshForReminders()
        assertRings("taken on the web", false)
    }

    /** What waits is an extra dose, so the one of the morning is still to be taken. */
    @Test
    fun `taken more than six hours ahead without a connection it still rings in the morning`() = onMain {
        world.now("2026-12-23T22:30")
        val app = app()
        app.refreshForReminders()
        isDown = true
        val id = MedicationIntake.synthesizedPlaceholderID("med-1", tomorrow)
        assertEquals(WriteOutcome.Queued, app.medicationsStore.markIntakeQuickReturningUndo(id, IntakeStatus.taken).first)
        app.settle()
        assertRings("it waits", true)
        app.refreshForReminders()
        assertRings("the list is read again", true)
        isDown = false
        world.now("2026-12-23T22:40")
        app().refreshForReminders()
        assertRings("sent", true)
        assertEquals(null, doses.at(tomorrow)?.takenAt)
    }

    @Test
    fun `taken back it rings in the morning, with and without a connection`() {
        for ((takenOffline, undoneOffline) in listOf(false to false, false to true, true to true)) onMain {
            val case = "taken ${if (takenOffline) "without" else "with"}, undone ${if (undoneOffline) "without" else "with"} a connection"
            world.now("2026-12-23T23:30")
            isDown = false
            val app = app()
            app.refreshForReminders()
            assertRings("$case: open", true)
            isDown = takenOffline
            val (outcome, undo) = app.takeTomorrows()
            assertEquals(case, if (takenOffline) WriteOutcome.Queued else WriteOutcome.Success, outcome)
            app.settle()
            assertFalse("$case: taken", ringsTomorrow())
            world.now("2026-12-23T23:36")
            // The planner has read it from the server by now.
            app.refreshForReminders()
            assertFalse("$case: read again", ringsTomorrow())

            isDown = undoneOffline
            app.medicationsStore.undoIntakeMark(checkNotNull(undo))
            app.settle()
            assertRings("$case: undone", true)
            val next = app()
            world.now("2026-12-23T23:42")
            next.refreshForReminders()
            assertRings("$case: the app opened anew", true)
            isDown = false
            world.now("2026-12-23T23:58")
            next.refreshForReminders()
            assertRings("$case: back online", true)
            assertEquals(case, null, doses.at(tomorrow)?.takenAt)
        }
    }
}

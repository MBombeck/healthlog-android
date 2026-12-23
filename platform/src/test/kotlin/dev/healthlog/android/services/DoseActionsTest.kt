package dev.healthlog.android.services

import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The buttons of a reminder against a real server on this machine: stored first, then gone from the shade, then sent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = ReminderTestApplication::class)
class DoseActionsTest {
    @get:Rule
    val world = ReminderTestWorld()

    private val server = MockWebServer()
    private val sent = CopyOnWriteArrayList<String>()

    /** What was in the shade and in the outbox at the moment the server was asked. */
    private val whenAsked = CopyOnWriteArrayList<Pair<Int, Int>>()
    private var isOnline = true

    @Volatile
    private var entry = """{"index":0,"status":"inserted","id":"row-1"}"""

    @Volatile
    private var status = 200
    private lateinit var outbox: OutboxStore
    private lateinit var reminders: DoseReminders

    @Before
    fun start() {
        Bundle.main = Bundle(bundleIdentifier = "dev.healthlog.android.debug", isDebug = true)
        outbox = OutboxStore.makeInMemory(world.context, PlainOutboxPayloads())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                sent += request.body?.utf8().orEmpty()
                whenAsked += world.shown.size to runBlocking { outbox.snapshot().size }
                val body = if (status == 200) """{"data":{"processed":1,"entries":[$entry]},"error":null}""" else """{"data":null,"error":"refused","meta":{"errorCode":"x"}}"""
                return MockResponse.Builder().code(status).setHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        reminders = world.process()
        world.load(reminders, world.medication())
        world.now("2026-12-23T08:00")
        reminders.rearm(Cause.alarm)
        world.now("2026-12-23T08:07")
    }

    @After
    fun stop() {
        server.close()
        Bundle.main = Bundle()
    }

    private val doseKey: String
        get() = "med-1@${world.at("2026-12-23T08:00").epochSecond}"

    private fun actions(): DoseActions {
        val keychain = InMemoryKeychain(
            mapOf(KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1", KeychainKey.userID to "user-1"),
        )
        val container = AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = InMemoryUserDefaults(),
            networkPathMonitor = { it(isOnline) },
            openOutboxStore = { outbox },
            openCache = { SWRCache.makeInMemory(world.context) },
            webAuthenticationDriver = null,
            // The same ledger the reminders read.
            filesDirectory = world.closed,
        )
        return DoseActions(container, reminders)
    }

    private fun waiting() = runBlocking { outbox.snapshot() }

    @Test
    fun `taken goes to the server once, with the slot it stands for`() = runBlocking {
        val answer = UUID.randomUUID().toString()
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertTrue(sent.single(), """"medicationId":"med-1","scheduledFor":"2026-12-23T07:00:00Z","takenAt":"2026-12-23T07:00:00Z","skipped":false""" in sent.single())
        assertEquals("gone from the shade and safe in the outbox before anything was sent", listOf(0 to 1), whenAsked.toList())
        assertEquals(0, world.shown.size)
        assertEquals(0, waiting().size)
        assertTrue("noted on this phone", world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        // The same button again, as a hasty thumb does it.
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertEquals(1, sent.size)
    }

    @Test
    fun `two taps at once are one dose`() = runBlocking {
        val answer = UUID.randomUUID().toString()
        List(4) { async(kotlinx.coroutines.Dispatchers.Default) { actions().perform(DoseNotification.Button.take, doseKey, answer) } }.awaitAll()
        assertEquals(1, sent.size)
    }

    @Test
    fun `skipped is said as skipped`() = runBlocking {
        actions().perform(DoseNotification.Button.skip, doseKey, UUID.randomUUID().toString())
        assertTrue(sent.single(), """"skipped":true""" in sent.single() && "takenAt" !in sent.single())
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `without a connection the dose waits in the outbox and the reminder is gone`() = runBlocking {
        isOnline = false
        val answer = UUID.randomUUID().toString()
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertEquals(0, sent.size)
        assertEquals(0, world.shown.size)
        val row = waiting().single()
        assertEquals(OutboxKind.takeMedication.rawValue, row.kindRaw)
        assertEquals("the key it will be sent under is the one of this notification", answer, row.idempotencyKey)
        assertTrue("it counts as taken here", world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        for (cause in Cause.entries) world.process().rearm(cause)
        assertEquals("and does not ring again", 0, world.shown.size)
    }

    @Test
    fun `when the process ends after the dose was stored, the next tap only clears the shade`() = runBlocking {
        val answer = UUID.randomUUID().toString()
        OutboxQueue(outbox, currentOwnerProvider = { "user-1" }).enqueue(
            OutboxQueue.Operation(id = UUID.fromString(answer), kind = OutboxKind.takeMedication, payload = "{}".encodeUtf8(), idempotencyKey = answer),
        )
        assertEquals(1, world.shown.size)
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertEquals(0, world.shown.size)
        assertEquals("one row, sent by the replay", 1, waiting().size)
        assertEquals(0, sent.size)
    }

    @Test
    fun `when the process ends before that, the reminder still stands`() = runBlocking {
        // Nothing was stored yet: another process shows the same dose with the same buttons.
        assertEquals(1, world.shown.size)
        reminders = world.process()
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(1, sent.size)
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `somebody else was first, and that is said`() = runBlocking {
        entry = """{"index":0,"status":"alreadyTaken","id":"row-0","takenAt":"2026-12-23T06:50:00Z","takenVia":"WEB"}"""
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(listOf("med.already_taken.title"), world.titles)
        assertEquals(0, waiting().size)
    }

    @Test
    fun `a refused dose is as open as before`() = runBlocking {
        status = 422
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals("the reminder is back", listOf("Secretin"), world.titles)
        assertEquals(0, waiting().size)
        assertTrue(!world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
    }

    @Test
    fun `away from the zone of the account the dose is pinned onto its slot there`() = runBlocking {
        // Eight in Bangkok is two at night in Berlin, and the account's slot is eight in Berlin.
        val bangkok = java.time.ZoneId.of("Asia/Bangkok")
        HLClock.hold(world.at("2026-12-24T01:00"), bangkok)
        reminders.rearm(Cause.timeZone)
        HLClock.hold(world.at("2026-12-24T02:00"), bangkok)
        reminders.rearm(Cause.alarm)
        actions().perform(DoseNotification.Button.take, "med-1@${world.at("2026-12-24T02:00").epochSecond}", UUID.randomUUID().toString())
        assertTrue(sent.single(), """"forceSlotInstant":"2026-12-24T07:00:00Z"""" in sent.single())
    }

    @Test
    fun `a notification of an account that is gone does nothing`() = runBlocking {
        reminders.clear()
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(0, sent.size)
        assertEquals(0, waiting().size)
        assertEquals(null as DoseAlarm?, reminders.rung(doseKey))
    }
}

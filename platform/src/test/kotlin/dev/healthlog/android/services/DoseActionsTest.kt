package dev.healthlog.android.services

import android.app.Notification
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.MedicationDoseWindowDTO
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Shadows.shadowOf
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

    /** Nothing can be written: the disk is full. */
    @Volatile
    private var isFull = false

    @Volatile
    private var refusedToOpen = 0

    /** Between the arrival of a dose and its answer. */
    @Volatile
    private var beforeAnswer: () -> Unit = {}

    /** The server takes the request and never answers. */
    @Volatile
    private var isSilent = false
    private val silence = CountDownLatch(1)

    @Volatile
    private var entry = """{"index":0,"status":"inserted","id":"row-1"}"""

    @Volatile
    private var status = 200

    /** The server of today, which refuses a second dose by itself. */
    private var capabilities = MedicationCapability.entries.toSet()
    private lateinit var outbox: OutboxStore
    private lateinit var reminders: DoseReminders

    @Before
    fun start() {
        Bundle.main = Bundle(bundleIdentifier = "dev.healthlog.android.debug", isDebug = true)
        outbox = OutboxStore.makeInMemory(world.context, PlainOutboxPayloads())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (isSilent) {
                    silence.await()
                    return MockResponse.Builder().code(503).build()
                }
                sent += request.body?.utf8().orEmpty()
                beforeAnswer()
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
        silence.countDown()
        server.close()
        DoseReminders.shared = null
        Bundle.main = Bundle()
    }

    private val doseKey: String
        get() = "med-1@${world.at("2026-12-23T08:00").epochSecond}"

    /** How often an open page was told. */
    @Volatile
    private var pages = 0

    private fun actions() = container().let { DoseActions(it.medicationsRepo, it.outbox, reminders, reminders.notification, it.externalTakeLog, it.defaults) { pages += 1 } }

    private fun container(): AppContainer {
        val keychain = InMemoryKeychain(
            mapOf(KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1", KeychainKey.userID to "user-1"),
        )
        return AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(capabilities, it) },
            networkPathMonitor = { it(NetworkPath(isOnline)) },
            openOutboxStore = {
                if (isFull) {
                    refusedToOpen += 1
                    error("no space left")
                }
                outbox
            },
            openCache = { SWRCache.makeInMemory(world.context) },
            webAuthenticationDriver = null,
            // The same ledger the reminders read.
            filesDirectory = world.closed,
        )
    }

    private val takes: List<ExternalTakeLog.Entry>
        get() = ExternalTakeLog(world.closed.resolve(ExternalTakeLog.filename)).read()

    /** Android ends a button after a few seconds, wherever it is: here as soon as [isFarEnough], with the server still being waited for. */
    private suspend fun performCutOff(answer: String, isFarEnough: () -> Boolean) = coroutineScope {
        val tap = async(Dispatchers.Default) { actions().perform(DoseNotification.Button.take, doseKey, answer) }
        withTimeout(receiverTime) { while (!isFarEnough()) delay(10) }
        assertTrue("the server is still waited for", tap.isActive)
        tap.cancelAndJoin()
    }

    /** The receivers work beside the test, and what they load comes back on the main thread. */
    private fun until(what: String, look: () -> Boolean) {
        val end = System.nanoTime() + receiverTime.inWholeNanoseconds
        while (!look()) {
            check(System.nanoTime() < end) { "$what: not in time" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** What has to hold as soon as the dose is stored, whatever the server does. */
    private fun assertWaits(answer: String) {
        assertEquals(0, world.shown.size)
        val row = waiting().single()
        assertEquals(OutboxKind.takeMedication.rawValue, row.kindRaw)
        assertEquals("the key it will be sent under is the one of this notification", answer, row.idempotencyKey)
        assertTrue("it counts as taken here", world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        assertEquals("the app offers to undo it", listOf<String?>(answer), takes.map { it.idempotencyKey })
        assertEquals("a job sends it", 1, world.sends)
        for (cause in Cause.entries) world.process().rearm(cause)
        world.restart()
        world.process().rearm(Cause.boot)
        assertEquals("and does not ring again", 0, world.shown.size)
    }

    private fun waiting() = runBlocking { outbox.snapshot() }

    @Test
    fun `taken goes to the server once, with the slot it stands for`() = runBlocking {
        val answer = UUID.randomUUID().toString()
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertTrue(sent.single(), """"medicationId":"med-1","scheduledFor":"2026-12-23T07:00:00Z","takenAt":"2026-12-23T07:07:00Z","skipped":false""" in sent.single())
        assertEquals("gone from the shade and safe in the outbox before anything was sent", listOf(0 to 1), whenAsked.toList())
        assertEquals(0, world.shown.size)
        assertEquals(0, waiting().size)
        assertTrue("noted on this phone", world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        // The same button again, as a hasty thumb does it.
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertEquals(1, sent.size)
    }

    /** The clock was put right after the ring. Before the window of the person opens the server needs the pin. */
    @Test
    fun `half an hour before a narrow window the dose is pinned, inside of it named`() = runBlocking {
        val window = MedicationDoseWindowDTO(timeOfDay = "08:00", start = "07:45", end = "08:30")
        world.load(
            reminders,
            world.medication(times = intArrayOf(8)) { medication ->
                medication.copy(schedule = MedicationSchedule(entries = medication.schedule.entries.map { it.copy(doseWindows = listOf(window)) }))
            },
        )
        for ((time, isPinned) in listOf("2026-12-23T07:30" to true, "2026-12-23T07:50" to false)) {
            world.now(time)
            actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
            assertEquals("$time: ${sent.last()}", isPinned, "\"forceSlotInstant\":\"2026-12-23T07:00:00Z\"" in sent.last())
        }
        assertEquals(2, sent.size)
    }

    @Test
    fun `a server that would file a late dose outside the plan is told the planned time`() = runBlocking {
        capabilities = capabilities - MedicationCapability.alreadyTaken
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertTrue(sent.single(), "\"takenAt\":\"2026-12-23T07:00:00Z\"" in sent.single())
    }

    @Test
    fun `filed as an extra dose it leaves the one that rang open, and the reminder stands`() = runBlocking {
        entry = "{\"index\":0,\"status\":\"inserted\",\"id\":\"row-1\",\"slotInstant\":null}"
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(listOf("Secretin"), world.titles)
        assertTrue(!world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        assertEquals("it was sent and can be taken back", 1, takes.size)
        assertEquals(0, waiting().size)
    }

    @Test
    fun `two taps at once are one dose`() = runBlocking {
        val answer = UUID.randomUUID().toString()
        List(4) { async(Dispatchers.Default) { actions().perform(DoseNotification.Button.take, doseKey, answer) } }.awaitAll()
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
        // The last thing that needs no server: a page that is open shows it.
        performCutOff(answer) { pages == 1 }
        assertEquals(0, sent.size)
        assertWaits(answer)
    }

    @Test
    fun `stored nowhere and not sent, the same button works again`() = runBlocking {
        isOnline = false
        isFull = true
        val answer = UUID.randomUUID().toString()
        performCutOff(answer) { refusedToOpen > 0 }
        assertEquals("the reminder still stands", 1, world.shown.size)
        assertTrue("and the dose is open", !world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        isOnline = true
        isFull = false
        actions().perform(DoseNotification.Button.take, doseKey, answer)
        assertEquals(1, sent.size)
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `a server that never answers changes nothing about it`() = runBlocking {
        isSilent = true
        val answer = UUID.randomUUID().toString()
        performCutOff(answer) { world.sends == 1 }
        assertWaits(answer)
    }

    @Test
    fun `the button itself is done before Android ends it, with nobody to talk to`() {
        isOnline = false
        ApplicationProvider.getApplicationContext<ReminderTestApplication>().opened = container()
        DoseReminders.shared = reminders
        val answer = UUID.randomUUID().toString()
        val tap = Intent(DoseNotification.Button.take.action).putExtra(DoseNotification.doseKeyExtra, doseKey).putExtra(DoseNotification.answerIDExtra, answer)
        DoseActionReceiver().onReceive(world.context, tap)
        until("the job that sends it") { world.sends == 1 }
        assertWaits(answer)
    }

    @Test
    fun `an alarm and a restart come through their receivers`() {
        isOnline = false
        ApplicationProvider.getApplicationContext<ReminderTestApplication>().opened = container()
        DoseReminders.shared = reminders
        world.now("2026-12-23T20:00")
        DoseAlarmReceiver().onReceive(world.context, DoseAlarmScheduler.intent(world.context, "any"))
        until("the evening dose") { world.shown.size == 2 }
        assertEquals(Cause.alarm, world.log.read().last().cause)
        // The notifications stand before the alarm has written down what it did, and no phone restarts under a process that lives on.
        runBlocking { reminders.openDoses() }
        world.restart()
        ReminderRestoreReceiver().onReceive(world.context, Intent(Intent.ACTION_BOOT_COMPLETED))
        until("both again") { world.shown.size == 2 && world.set.isNotEmpty() }
    }

    /** Nobody has a list of the medications here: the phone goes by what it keeps for the reminders alone. */
    @Test
    fun `a dose booked with the app closed takes no other alarm, nor do a restart and the hourly look after it`() = runBlocking {
        world.load(reminders, world.medication { it.copy(criticalAlarmEnabled = true) })
        val ahead = world.set.filter { it > "2026-12-23T08:07" }
        assertTrue("$ahead", "2026-12-23T20:00" in ahead && "2026-12-24T08:00" in ahead)
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(ahead, world.set)
        for (cause in listOf(Cause.boot, Cause.refresh, Cause.update, Cause.launch)) {
            if (cause == Cause.refresh || cause == Cause.launch) world.loseAlarms() else world.restart()
            world.process().rearm(cause)
            assertEquals("$cause", ahead, world.set)
            assertEquals("$cause", 0, world.shown.size)
        }
    }

    /** The notification names its slot, so midnight changes nothing about it. */
    @Test
    fun `the reminder of last evening is answered for last evening after midnight`() = runBlocking {
        world.load(reminders, world.medication { it.copy(schedule = world.daily(TimeOfDay(23, 30))) })
        world.now("2026-12-23T23:30")
        reminders.rearm(Cause.alarm)
        world.now("2026-12-24T00:10")
        val evening = "med-1@${world.at("2026-12-23T23:30").epochSecond}"
        actions().perform(DoseNotification.Button.take, evening, UUID.randomUUID().toString())
        assertTrue(sent.single(), "\"scheduledFor\":\"2026-12-23T22:30:00Z\",\"takenAt\":\"2026-12-23T23:10:00Z\"" in sent.single())
        assertTrue(world.ledger.contains("med-1", world.at("2026-12-23T23:30")))
        assertTrue("tonight still rings", !world.ledger.contains("med-1", world.at("2026-12-24T23:30")) && "2026-12-24T23:30" in world.set)
    }

    @Test
    fun `an answer on the third day counts as well`() = runBlocking {
        world.now("2026-12-25T17:00")
        reminders.rearm(Cause.refresh)
        assertEquals(1, world.shown.size)
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(1, sent.size)
        assertEquals(0, world.shown.size)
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
        assertTrue("that dose settles it", world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        assertEquals("and it is not ours to undo", 0, takes.size)
    }

    @Test
    fun `a refused dose is as open as before`() = runBlocking {
        status = 422
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals("the reminder is back", listOf("Secretin"), world.titles)
        val said = world.shown.single().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue("and says why: $said", said.endsWith("refused"))
        assertEquals(0, waiting().size)
        assertTrue(!world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
        assertEquals(0, takes.size)
        world.restart()
        world.process().rearm(Cause.boot)
        assertEquals("also after a restart", listOf("Secretin"), world.titles)
    }

    @Test
    fun `away from the zone of the account the dose is pinned onto its slot there`() = runBlocking {
        // Eight in Bangkok is two at night in Berlin, and the account's slot is eight in Berlin.
        val bangkok = java.time.ZoneId.of("Asia/Bangkok")
        HLClock.hold(world.at("2026-12-24T01:00"), bangkok)
        reminders.rearm(Cause.timeZone)
        HLClock.hold(world.at("2026-12-24T02:00"), bangkok)
        reminders.rearm(Cause.alarm)
        actions().perform(DoseNotification.Button.take, "med-1@${world.at("2026-12-24T08:00").epochSecond}", UUID.randomUUID().toString())
        assertTrue(sent.single(), """"forceSlotInstant":"2026-12-24T07:00:00Z"""" in sent.single())
    }

    @Test
    fun `away from the zone of the account, answered in the minute of its slot there, the dose is named`() = runBlocking {
        val bangkok = java.time.ZoneId.of("Asia/Bangkok")
        HLClock.hold(world.at("2026-12-24T01:00"), bangkok)
        reminders.rearm(Cause.timeZone)
        HLClock.hold(world.at("2026-12-24T02:00"), bangkok)
        reminders.rearm(Cause.alarm)
        HLClock.hold(world.at("2026-12-24T08:00").plusSeconds(20), bangkok)
        actions().perform(DoseNotification.Button.take, "med-1@${world.at("2026-12-24T08:00").epochSecond}", UUID.randomUUID().toString())
        assertTrue(sent.single(), """"scheduledFor":"2026-12-24T07:00:00Z"""" in sent.single() && "forceSlotInstant" !in sent.single())
    }

    /** The clock of the phone was put back after the reminder came: the dose lies three hours ahead of the tap. */
    @Test
    fun `answered well before its time the dose is pinned`() = runBlocking {
        world.now("2026-12-23T05:00")
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertTrue(sent.single(), """"forceSlotInstant":"2026-12-23T07:00:00Z"""" in sent.single())
    }

    @Test
    fun `answered well before its time without a connection it waits pinned`() = runBlocking {
        world.now("2026-12-23T05:00")
        isOnline = false
        performCutOff(UUID.randomUUID().toString()) { pages == 1 }
        assertTrue(""""forceSlotInstant":"2026-12-23T07:00:00Z"""" in waiting().single().payload.utf8())
    }

    @Test
    fun `a notification of an account that is gone records nothing, and says so`() = runBlocking {
        reminders.clear()
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(listOf("med.action_not_saved.title"), world.titles)
        assertEquals(0, sent.size)
        assertEquals(0, waiting().size)
        assertEquals(null as DoseAlarm?, reminders.rung(doseKey))
    }

    @Test
    fun `refused for a medication that is gone, the answer is not swallowed`() = runBlocking {
        entry = """{"index":0,"status":"skipped","reason":"medication_not_found"}"""
        // The list without it comes while the answer is on its way.
        beforeAnswer = { world.load(reminders) }
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(listOf("med.action_not_saved.title"), world.titles)
        assertEquals(0, waiting().size)
        assertTrue("the dose is open", !world.ledger.contains("med-1", world.at("2026-12-23T08:00")))
    }

    @Test
    fun `a key that names another dose is refused in words, and the reminder stands`() = runBlocking {
        entry = """{"index":0,"status":"skipped","reason":"idempotency_key_reused"}"""
        actions().perform(DoseNotification.Button.take, doseKey, UUID.randomUUID().toString())
        assertEquals(listOf("Secretin"), world.titles)
        assertTrue("med.intake.error.notSaved" in world.shown.single().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(0, waiting().size)
    }
}

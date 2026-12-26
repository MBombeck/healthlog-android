package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.context
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.RecordedRequest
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

/**
 * "Delete all cycle data" against what waits on this phone. The server deletes
 * for good and keeps no mark, so an entry that arrives afterwards is written
 * again. An entry from before the wipe must not, one from after it must.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CycleWipeTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val nowhere = TestServer()

    private var now: Instant = Instant.parse("2026-12-24T08:00:00Z")
        set(value) {
            field = value
            HLClock.hold(value, ZoneId.of("Europe/Berlin"))
        }

    /** What the server has. */
    private val days = ConcurrentSkipListSet<String>()
    private val periods = ConcurrentSkipListSet<String>()

    /** Nothing but a 503 for entries, so that they wait. */
    private var entriesFail = false

    /** What the wipe answers once it did its work, or null for the usual. */
    private var wipeAnswer: Answer? = null
    private var wipes = true

    /** Holds the answer to the matching request back until it is opened. */
    private var gate: Pair<(RecordedRequest) -> Boolean, CountDownLatch>? = null

    private lateinit var store: OutboxStore

    @Before
    fun prepare() {
        now = now
        UserDefaults.standard = InMemoryUserDefaults()
        store = OutboxStore.makeInMemory(context, PlainOutboxPayloads())
        server.answer = ::answer
    }

    @After
    fun release() {
        gate?.second?.countDown()
        HLClock.release()
    }

    private fun RecordedRequest.isWipe() = method == "DELETE" && url.encodedPath == "/api/cycle/all"
    private fun RecordedRequest.isEntry() = method != "GET" && url.encodedPath.startsWith("/api/cycle/") && !isWipe()

    private fun answer(request: RecordedRequest): Answer {
        gate?.let { (matches, latch) -> if (matches(request)) latch.await(20, TimeUnit.SECONDS) }
        val body = request.body?.utf8().orEmpty()
        fun date(text: String) = Json.parseToJsonElement(text).jsonObject.getValue("date").jsonPrimitive.content
        return when {
            request.isWipe() -> {
                if (wipes) {
                    days.clear()
                    periods.clear()
                }
                wipeAnswer ?: Answer.data("""{"purged":true,"dayLogs":1}""")
            }
            !request.isEntry() -> Answer.data("[]")
            entriesFail -> Answer(503)
            request.url.encodedPath == "/api/cycle/period" -> Answer.data("{}").also { periods += date(body) }
            request.url.encodedPath == "/api/cycle/day-logs/bulk" -> {
                Json.parseToJsonElement(body).jsonObject.getValue("entries").jsonArray.forEach { days += date(it.toString()) }
                Answer.data("""{"entries":[{"index":0,"status":"inserted","id":"day-1"}]}""")
            }
            else -> Answer.data("""{"id":"day-1","date":"${date(body)}"}""").also { days += date(body) }
        }
    }

    /** One run of the app: what is stored outlives it, everything else begins anew. */
    private inner class App(network: World = World(server)) {
        val outbox = OutboxQueue(store, currentOwnerProvider = { "hermetic-user" })
        val repo = CycleRepository(network.api, outbox)
        val replay = OutboxReplayService(
            outbox = outbox, medicationsRepo = MedicationsRepository(network.api, outbox), currentUserProvider = { "hermetic-user" },
            clock = { now }, pause = {}, cycleRepo = repo,
        )

        suspend fun day(date: String): HLError? = attempt { repo.logDayLog(CycleDayLogWrite(date = date, flow = CycleFlowLevel.light, loggedAt = "${date}T08:00:00Z")) }

        suspend fun period(date: String): HLError? =
            attempt { repo.period(CyclePeriodRequest(CyclePeriodAction.start, date = date, loggedAt = "${date}T08:00:00Z")) }

        suspend fun wipe(): HLError? = attempt { repo.purgeAll() }

        suspend fun waiting(): List<OutboxKind> = outbox.snapshot().map { it.kind }

        /** Two passes, each later than any pause of a row. */
        suspend fun sendWhatWaits() = repeat(2) {
            now = now.plusSeconds(120)
            replay.runOnce()
            while (replay.isRunning) delay(10)
        }
    }

    private suspend fun attempt(body: suspend () -> Unit): HLError? = try {
        body()
        null
    } catch (error: HLError) {
        error
    }

    /** A day and a period wait on the phone, another day is on the server. */
    private suspend fun waitingEntries(): App {
        days += "2026-12-01"
        entriesFail = true
        return App().also {
            assertNotNull(it.day("2026-12-14"))
            assertNotNull(it.period("2026-12-12"))
            entriesFail = false
            now = now.plusSeconds(60)
        }
    }

    private suspend fun until(what: String, holds: suspend () -> Boolean) {
        repeat(500) {
            if (holds()) return
            delay(10)
        }
        throw AssertionError(what)
    }

    private fun background(body: suspend CoroutineScope.() -> Unit) = CoroutineScope(Dispatchers.Default).launch(block = body)

    @Test
    fun `after a confirmed wipe nothing from before it comes back, and what is noted later stays`() = runBlocking {
        for (restarts in listOf(false, true)) {
            var app = waitingEntries()
            assertNull(app.wipe())
            if (restarts) app = App()
            assertEquals("restarts $restarts", emptyList<OutboxKind>(), app.waiting())
            entriesFail = true
            now = now.plusSeconds(60)
            assertNotNull(app.day("2026-12-24"))
            entriesFail = false
            app.sendWhatWaits()
            assertEquals("restarts $restarts", listOf("2026-12-24"), days.toList())
            assertEquals("restarts $restarts", emptyList<String>(), periods.toList())
        }
    }

    @Test
    fun `a wipe that was refused takes nothing, and the entries go out`() = runBlocking {
        val refusals = listOf(Answer.refusal(403, "cycle.disabled"), Answer.refusal(403, "module.disabled"), Answer.refusal(422, "other"))
        for (refusal in refusals) for (restarts in listOf(false, true)) {
            days.clear()
            periods.clear()
            wipes = false
            wipeAnswer = refusal
            var app = waitingEntries()
            assertNotNull(app.wipe())
            if (restarts) app = App()
            assertEquals("$refusal", 2, app.waiting().size)
            app.sendWhatWaits()
            assertEquals("$refusal", listOf("2026-12-01", "2026-12-14"), days.toList())
            assertEquals("$refusal", listOf("2026-12-12"), periods.toList())
            assertEquals("$refusal", emptyList<OutboxKind>(), app.waiting())
        }
    }

    @Test
    fun `a wipe that never left the phone takes nothing either`() = runBlocking {
        val dead = World(nowhere)
        nowhere.stop()
        for (restarts in listOf(false, true)) {
            days.clear()
            periods.clear()
            waitingEntries()
            assertEquals(HLError.Offline, App(dead).wipe())
            val app = App()
            if (restarts) App()
            app.sendWhatWaits()
            assertEquals(listOf("2026-12-01", "2026-12-14"), days.toList())
            assertEquals(listOf("2026-12-12"), periods.toList())
        }
    }

    @Test
    fun `while nobody knows whether it was wiped the older entries wait and the later ones go`() = runBlocking {
        for (restarts in listOf(false, true)) {
            wipeAnswer = Answer(503)
            var app = waitingEntries()
            assertNotNull(app.wipe())
            if (restarts) app = App()
            now = now.plusSeconds(60)
            // The very day an older entry waits for, and another one.
            assertNull("restarts $restarts", app.day("2026-12-14"))
            entriesFail = true
            assertNotNull(app.day("2026-12-24"))
            entriesFail = false
            app.sendWhatWaits()
            assertEquals("restarts $restarts", listOf("2026-12-14", "2026-12-24"), days.toList())
            assertEquals("restarts $restarts", emptyList<String>(), periods.toList())
            assertTrue("the older one is still there", OutboxKind.cyclePeriod in app.waiting())

            // Once more, and this time it is confirmed.
            wipeAnswer = null
            now = now.plusSeconds(60)
            assertNull(app.wipe())
            app.sendWhatWaits()
            assertEquals(emptyList<OutboxKind>(), app.waiting())
            assertEquals(emptyList<String>(), days.toList() + periods)
        }
    }

    @Test
    fun `whoever wants the held entries all the same has them sent`() = runBlocking {
        for (restarts in listOf(false, true)) {
            days.clear()
            periods.clear()
            wipeAnswer = Answer(503)
            var app = waitingEntries()
            assertNotNull(app.wipe())
            assertTrue(app.repo.isPurgeUnsettled)
            if (restarts) app = App()
            app.sendWhatWaits()
            assertEquals(2, app.waiting().size)
            app.repo.keepWaitingEntries()
            if (restarts) app = App()
            app.sendWhatWaits()
            assertEquals(emptyList<OutboxKind>(), app.waiting())
            assertEquals(listOf("2026-12-14"), days.toList())
            assertEquals(listOf("2026-12-12"), periods.toList())
        }
    }

    /** The first wipe may have happened, so a no to the second does not send what the first one holds. */
    @Test
    fun `a refusal after a wipe without an answer settles nothing`() = runBlocking {
        wipeAnswer = Answer(503)
        val app = waitingEntries()
        assertNotNull(app.wipe())
        now = now.plusSeconds(60)
        wipeAnswer = Answer.refusal(403, "cycle.disabled")
        assertNotNull(app.wipe())
        assertTrue(app.repo.isPurgeUnsettled)
        app.sendWhatWaits()
        assertEquals(2, app.waiting().size)
        assertEquals(emptyList<String>(), days.toList() + periods)
    }

    @Test
    fun `an app that ends in the middle of a wipe does not know either`() = runBlocking {
        waitingEntries()
        val latch = CountDownLatch(1)
        gate = Pair({ it.isWipe() }, latch)
        val first = App()
        val wipe = background { first.wipe() }
        until("asked") { server.requests.any { it.isWipe() } }
        // The process is gone: nobody takes note of anything any more.
        val app = App()
        latch.countDown()
        app.sendWhatWaits()
        assertEquals(emptyList<String>(), days.toList() + periods)
        wipe.cancelAndJoin()
    }

    @Test
    fun `an entry on its way arrives before the wipe`() = runBlocking {
        for (replayed in listOf(false, true)) {
            days.clear()
            var app = App()
            if (replayed) {
                entriesFail = true
                app.day("2026-12-14")
                entriesFail = false
                now = now.plusSeconds(120)
                app = App()
            }
            server.requests.clear()
            val latch = CountDownLatch(1)
            gate = Pair({ it.isEntry() }, latch)
            val entry = background { if (replayed) app.replay.runOnce() else app.day("2026-12-14") }
            until("sent") { server.requests.any { it.isEntry() } }
            now = now.plusSeconds(1)
            val wipe = async(Dispatchers.Default) { app.wipe() }
            delay(300)
            assertEquals("replayed $replayed: the wipe waits", 0, server.requests.count { it.isWipe() })
            latch.countDown()
            assertNull(wipe.await())
            entry.join()
            gate = null
            assertEquals("replayed $replayed", emptyList<String>(), days.toList())
        }
    }

    @Test
    fun `nothing of the cycle is sent while the wipe runs, and what was noted meanwhile goes afterwards`() = runBlocking {
        val app = waitingEntries()
        server.requests.clear()
        val latch = CountDownLatch(1)
        gate = Pair({ it.isWipe() }, latch)
        val wipe = async(Dispatchers.Default) { app.wipe() }
        until("asked") { server.requests.any { it.isWipe() } }
        now = now.plusSeconds(1)
        val noted = async(Dispatchers.Default) { app.day("2026-12-24") }
        app.replay.runOnce()
        delay(300)
        assertEquals(emptyList<String>(), server.requests.filter { it.isEntry() }.map { it.url.encodedPath })
        latch.countDown()
        assertNull(wipe.await())
        assertTrue("it is saved", checkNotNull(noted.await()).shouldPersistToOutbox)
        // It goes by itself, without waiting for a next occasion.
        until("the later entry arrives") { days.toList() == listOf("2026-12-24") }
        until("nothing waits") { app.waiting().isEmpty() }
        assertEquals(emptyList<String>(), periods.toList())
    }
}

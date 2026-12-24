package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.InsightsPrivacyMode
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.repositories.CoachConversationHistoryRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.repositories.InsightsLayoutRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.IntradayPulseRepository
import dev.healthlog.android.repositories.IntradayVitalRepository
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.SleepInsightsRepository
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.encodeJSON
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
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

/** Whoever waits for an answer may leave before it comes: a page is closed, the app goes and comes back. On iOS the wait goes on then, here it ends. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewLifecycleTest {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val zone = ZoneId.of("Europe/Berlin")
    private val world by lazy { World(server) }
    private val api by lazy { world.api }

    private val notFound = Answer.refusal(404, "not_found")

    /** The server answers once it is down. */
    @Volatile
    private var held = CountDownLatch(1)

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        held.countDown()
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    /** Everything waits until [held] is down, then it is [answer]. */
    private fun answerLater(answer: Answer) {
        val latch = CountDownLatch(1)
        held = latch
        server.requests.clear()
        server.answer = {
            check(latch.await(30, TimeUnit.SECONDS)) { "The test never let the answer go" }
            answer
        }
    }

    private suspend fun waitUntil(what: String, condition: suspend () -> Boolean) {
        repeat(500) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Waited in vain: $what, asked were ${server.asked}")
    }

    private suspend fun waitForRequests(count: Int) = waitUntil("request $count") { server.requests.size >= count }

    /** [ask], and the one who asked is gone before the answer. */
    private suspend fun CoroutineScope.leave(requests: Int = 1, ask: suspend () -> Unit) {
        val page = launch { ask() }
        waitForRequests(requests)
        page.cancelAndJoin()
    }

    private class Read(val name: String, val ask: suspend () -> Unit)

    /** The handle of the running request must go with the request, or nobody would ever ask again. */
    @Test
    fun `what the first one left behind keeps nobody else from asking`() = onMain {
        val nudge = CoachNudgeStore(CoachServerService(api))
        val score = HealthScoreStore(AnalyticsRepository(api))
        val targets = InsightsTargetsStore(InsightsTargetsRepository(api))
        val reads = listOf(
            Read("the dot at the coach") { nudge.refresh(coachEnabled = true, online = true) },
            Read("the parts of the score") { score.loadPillars(force = true) },
            Read("the course of the score") { score.loadHistory(force = true) },
            Read("the targets") { targets.load() },
        )
        for (read in reads) {
            answerLater(notFound)
            leave { read.ask() }
            held.countDown()
            // The first request goes on by itself. Once it is over the next one asks.
            waitUntil(read.name) {
                read.ask()
                server.requests.size > 1
            }
            assertEquals(read.name, 2, server.requests.size)
        }
    }

    /** No card would mean that the day is empty, and nobody has said so. */
    @Test
    fun `a day nobody waited for is asked for again`() = onMain {
        val vital = IntradayVitalStore(kind = IntradayVitalDTO.Kind.spo2, repo = IntradayVitalRepository(api))
        answerLater(notFound)
        leave { vital.load(zone) }
        assertFalse("the card stays", vital.hidesCard)
        assertFalse(vital.hasSettledOnce || vital.isLoading || vital.loadFailed)
        held.countDown()
        vital.load(zone)
        assertEquals(2, server.requests.size)
        assertTrue("now the server has said that there is nothing", vital.hasSettledOnce && vital.hidesCard)

        val pulse = IntradayPulseStore(IntradayPulseRepository(api))
        answerLater(notFound)
        leave { pulse.load(zone) }
        assertFalse(pulse.hasSettledOnce || pulse.isLoading || pulse.loadFailed)
        held.countDown()
        pulse.load(zone)
        assertEquals(2, server.requests.size)
        assertTrue(pulse.hasSettledOnce)
    }

    @Test
    fun `the nights and the parts of a report are asked for again as well`() = onMain {
        val sleep = SleepInsightsStore()
        val nights = SleepInsightsRepository(api)
        answerLater(notFound)
        leave(requests = 2) { sleep.load(nights) }
        held.countDown()
        sleep.load(nights)
        assertEquals("the rhythm and the stages, twice", 4, server.requests.size)

        val selection = ReportSelectionStore(capabilities = ServerCapabilitiesRepository(api), profiles = ReportSelectionRepository(api))
        answerLater(notFound)
        leave { selection.loadIfNeeded() }
        assertEquals("not loading for ever", ReportSelectionStore.Phase.Idle, selection.phase)
        held.countDown()
        selection.loadIfNeeded()
        assertEquals(2, server.requests.size)
    }

    // MARK: - The question that waits four seconds

    private fun grid(revalidating: Boolean) = Answer.data(
        """
        {"metrics":{"COINCIDENT_DEVIATION":{"metric":"COINCIDENT_DEVIATION","status":"ok","value":{"score":1},"revalidating":$revalidating,
          "coverage":{"requiredInputs":1,"presentInputs":1,"historyDays":30,"missing":[]},"confidence":null,"reason":null,
          "provenance":{"inputs":["RESTING_HEART_RATE"],"source":"DAY","windowDays":30,"computedAt":"2026-12-24T06:00:00.000Z"}}}}
        """,
    )

    private fun scores() = DerivedInsightsStore(DerivedMetricsRepository(api), pollDelay = 1000)

    @Test
    fun `pulling the page down ends the question that still waited`() = onMain {
        val store = scores()
        server.answer = { grid(revalidating = true) }
        store.load()
        assertTrue(store.warming)
        server.answer = { grid(revalidating = false) }
        store.refresh()
        assertFalse(store.warming)
        delay(1500)
        assertEquals(2, server.requests.size)
        assertEquals(1, store.metrics.size)
    }

    @Test
    fun `a sign-out ends it too, also after the page was pulled down`() = onMain {
        val store = scores()
        server.answer = { grid(revalidating = true) }
        store.load()
        server.answer = { grid(revalidating = false) }
        store.refresh()
        store.clearOnLogout()
        delay(1500)
        assertEquals(2, server.requests.size)
        assertFalse("nothing of a page nobody has opened", store.hasLoaded)
        assertTrue(store.metrics.isEmpty())
    }

    /** The task that asked again must not end itself before it has said what came. */
    @Test
    fun `the question that waited brings the answer`() = onMain {
        val store = scores()
        server.answer = { grid(revalidating = server.requests.size == 1) }
        store.load()
        assertTrue(store.warming)
        waitUntil("the second answer") { !store.warming && !store.isLoading }
        assertEquals(false, store.metrics.single().revalidating)
        delay(1500)
        assertEquals(2, server.requests.size)
    }

    // MARK: - A change without an answer

    /** iOS counts a write that was called off as one that failed. */
    @Test
    fun `a change nobody waited for goes back`() = onMain {
        val tiles = DashboardLayoutStore(DashboardRepository(api), defaults = InMemoryUserDefaults(mapOf(DashboardLayoutStore.defaultsMigrationKey to true)))
        answerLater(Answer.data("{}"))
        leave { tiles.setPinned(forId = "weight", pinned = false) }
        assertTrue(tiles.isPinned("weight"))
        held.countDown()

        val defaults = InMemoryUserDefaults()
        val pages = InsightsLayoutStore(InsightsLayoutRepository(api, outbox = world.outbox), defaults = defaults)
        val before = pages.layout
        answerLater(Answer.data("{}"))
        leave { pages.toggleVisible(forId = before.tiles.first().id) }
        assertEquals(before, pages.layout)
        val stored = InsightsLayoutStore(InsightsLayoutRepository(api, outbox = world.outbox), defaults = defaults).layout
        assertEquals("the one on the phone as well", before.tiles.associate { it.id to it.visible }, stored.tiles.associate { it.id to it.visible })
        held.countDown()

        val coach = AICoachSettingsStore(AICoachSettingsRepository(api), defaults = InMemoryUserDefaults())
        answerLater(Answer.data("{}"))
        leave { coach.setInsightsPrivacyMode(InsightsPrivacyMode.raw) }
        assertEquals(InsightsPrivacyMode.aggregated, coach.insightsPrivacyMode)
        assertFalse(coach.isInsightsWriteInFlight)
        held.countDown()
    }

    @Test
    fun `a conversation nobody saw deleted stands in the list again`() = onMain {
        val store = CoachConversationHistoryStore(CoachConversationHistoryRepository(api))
        fun talk(id: String) = """{"id":"$id","title":"$id","createdAt":"2026-12-24T06:00:00.000Z","updatedAt":"2026-12-24T06:00:00.000Z","messageCount":2}"""
        server.answer = { Answer.data("""{"conversations":[${talk("a")},${talk("b")},${talk("c")}],"nextCursor":null}""") }
        store.load()
        assertEquals(listOf("a", "b", "c"), store.conversations.map { it.id })
        answerLater(Answer.data("{}"))
        leave { store.deleteConversation("b") }
        assertEquals(listOf("a", "b", "c"), store.conversations.map { it.id })
    }

    /** The page goes because the account goes: nothing of it may come back with the rollback. */
    @Test
    fun `after a sign-out nothing goes back`() = onMain {
        val defaults = InMemoryUserDefaults()
        val pages = InsightsLayoutStore(InsightsLayoutRepository(api, outbox = world.outbox), defaults = defaults)
        val mine = pages.layout.let { layout -> layout.copy(tiles = layout.tiles.drop(1)) }
        server.answer = { request -> if (request.method == "GET") Answer.data(encoded(mine)) else Answer.data("{}") }
        pages.load()
        val stored = pages.layout
        answerLater(Answer.data("{}"))
        val page = launch { pages.toggleVisible(forId = stored.tiles.first().id) }
        waitForRequests(1)
        pages.clearOnLogout()
        page.cancelAndJoin()
        assertEquals(InsightsLayout.default, pages.layout)
        assertFalse(defaults.contains(InsightsLayoutStore.layoutCacheKey))
    }

    private fun encoded(layout: InsightsLayout) = encodeJSON(layout).decodeToString()
}

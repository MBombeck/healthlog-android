package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.context
import dev.healthlog.android.environment
import dev.healthlog.android.keychain
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.UserDefaults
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
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the container joins for the start page, Insights, the coach and the reports: who is asked, when, and who is not. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewContainerTest {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val defaults = InMemoryUserDefaults()
    private val shelf = SWRCache.makeInMemory(context)
    private val rows = OutboxStore.makeInMemory(context, PlainOutboxPayloads())
    private val phone = UserDefaults.standard
    private val consentHint = DismissedHint(DismissedHint.Family.aiConsentRequest)

    /** `ai` and `modules` of the account. */
    private var ai = "null"
    private var modules = "{}"
    private var hintsRefused = false

    @Volatile
    private var features = listOf("account.dismissed-hints")

    /** Set: what is asked for the day waits for it. */
    @Volatile
    private var held: CountDownLatch? = null

    @Before
    fun useMain() {
        Dispatchers.setMain(main)
        UserDefaults.standard = defaults
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(defaults)
        server.answer = ::answer
    }

    @After
    fun releaseMain() {
        held?.countDown()
        UserDefaults.standard = phone
        letGoOfMain()
        main.close()
    }

    private fun answer(request: RecordedRequest): Answer = when (val path = request.url.encodedPath) {
        "/api/auth/me" -> Answer.data("""{"id":"hermetic-user","modules":$modules,"ai":$ai,"dismissedHints":["ai-setup"]}""")
        "/api/user/ai-provider" -> Answer.data("""{"provider":"OPENAI","aiAvailable":true}""")
        "/api/version" -> Answer.data("""{"version":"1.51.0","features":[${features.joinToString(",") { "\"$it\"" }}]}""")
        "/api/insights/coach/nudge-status" -> Answer.data("""{"unread":true,"nudgedAt":"2026-12-24T06:00:00.000Z"}""")
        "/api/auth/me/dismissed-hints" ->
            if (hintsRefused) Answer(503, """{"data":null,"error":"down"}""") else Answer.data("""{"dismissedHints":["ai-setup","ai-consent-request"]}""")
        "/api/daily/digest" -> {
            held?.let { check(it.await(30, TimeUnit.SECONDS)) { "The test never let the answer go" } }
            Answer.data("""{"worthALook":[],"asks":[]}""")
        }
        "/api/daily/morning" ->
            Answer.data("""{"lead":{"rank":8,"key":"in_range","text":"All quiet.","language":"en"},"cards":[],"generatedAt":"x"}""")
        "/api/insights/derived/batch" -> Answer.data(
            """
            {"metrics":{"COINCIDENT_DEVIATION":{"metric":"COINCIDENT_DEVIATION","status":"ok","value":{"score":1},
              "coverage":{"requiredInputs":1,"presentInputs":1,"historyDays":30,"missing":[]},"confidence":null,"reason":null,
              "provenance":{"inputs":["RESTING_HEART_RATE"],"source":"DAY","windowDays":30,"computedAt":"2026-12-24T06:00:00.000Z"}}}}
            """,
        )
        "/api/meta/capabilities" -> Answer.data(
            """
            {"apiContractVersion":"1.51.0","share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],"selectionVersion":2,
             "groups":["vitals"],"leaves":["WEIGHT","PULSE","IMAGING_EXAMS"]}}
            """,
        )
        "/api/auth/me/report-selection" ->
            Answer.data("""{"profile":{"v":2,"leaves":["PULSE"],"format":"pdf","rangeDays":180,"includeCharts":false}}""")
        "/api/export/health-record" -> {
            held?.let { check(it.await(30, TimeUnit.SECONDS)) { "The test never let the answer go" } }
            Answer(503)
        }
        else -> Answer(404, """{"data":null,"error":"nothing at $path"}""")
    }

    /** A start with a stored session. */
    private fun container() = AppContainer(
        environment = environment(server),
        keychain = keychain(server),
        defaults = defaults,
        networkPathMonitor = { onUpdate -> onUpdate(NetworkPath(true)) },
        openOutboxStore = { rows },
        openCache = { shelf },
        webAuthenticationDriver = null,
    ).apply { activateStoredSession() }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun waitUntil(what: String, condition: suspend () -> Boolean) {
        repeat(500) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Waited in vain: $what, asked were ${server.asked}")
    }

    private fun count(request: String): Int = server.asked.count { it == request }

    // MARK: - The briefing

    @Test
    fun `the page of a metric and the briefing are pages with an AI`() = onMain {
        val container = container()
        assertFalse(container.aiConsentStore.hasAIPage)
        container.metricInsightsRepo.fetchAssessment(MetricKind.bloodPressure, "de")
        assertTrue(container.aiConsentStore.hasAIPage)
        container.aiConsentStore.resetForSessionEnd()
        container.overview.dailyBriefingStore.surfaceAppeared()
        assertTrue(container.aiConsentStore.hasAIPage)
    }

    /** What the server reports about AI opens the texts under a chart. The briefing waits for the word of the person on this phone. */
    @Test
    fun `nobody agreed on this phone, so no briefing is asked for`() = onMain {
        ai = """{"capabilities":{"briefing":{"available":true,"reason":null,"onDeviceAllowed":true}}}"""
        val container = container()
        container.moduleGate.load()
        assertTrue(container.moduleGate.reportsAICapabilities)
        assertTrue(container.overview.aiCapabilityGate.isAvailable(AICapabilityKey.briefing))
        val store = container.overview.dailyBriefingStore
        store.load()
        store.refreshIfStale()
        store.refresh()
        assertEquals(emptyList<String>(), server.asked.filter { "/api/insights/generate" in it })
        assertFalse(store.isGenerating || store.isLoading)
        assertNull("that is no error", store.error)
    }

    /** Not the server and not the setting alone: the provider that is set up, and the word given for it here. */
    @Test
    fun `agreed to on this phone the briefing is written, and no more once that is taken back`() = onMain {
        ai = """{"capabilities":{"briefing":{"available":true,"reason":null,"onDeviceAllowed":true}}}"""
        val container = container()
        container.moduleGate.load()
        val store = container.overview.dailyBriefingStore
        fun written() = count("POST /api/insights/generate")
        container.aiConsentStore.grant(`for` = AIProvider.anthropic)
        store.refresh()
        assertEquals("nobody knows the provider yet", 0, written())
        container.aiProviderStore.load()
        store.refresh()
        assertEquals("agreed to another one", 0, written())
        container.aiConsentStore.grant(`for` = AIProvider.openai)
        store.refresh()
        assertEquals(1, written())
        container.aiConsentStore.revoke(`for` = AIProvider.openai)
        store.refresh()
        assertEquals(1, written())
    }

    // MARK: - Coming back

    @Test
    fun `coming back lights the dot of the coach and tells which hints are closed`() = onMain {
        val container = container()
        container.refreshMedicationSlotGate()
        hintsRefused = true
        container.overview.dismissedHintsStore.dismiss(consentHint)
        assertEquals("it waits on the phone", listOf(consentHint.id), container.overview.dismissedHintsStore.snapshot.dismiss)
        hintsRefused = false
        server.requests.clear()
        container.foregroundNetworkRevalidate(authenticated = true)
        assertTrue(container.overview.coachNudgeStore.unread)
        assertEquals("closed here without a network", 1, count("PATCH /api/auth/me/dismissed-hints"))
        assertEquals(emptyList<String>(), container.overview.dismissedHintsStore.snapshot.dismiss)
        assertTrue("closed on another device", container.overview.dismissedHintsStore.isDismissed(DismissedHint(DismissedHint.Family.aiSetup)))
        // The next one within seconds is no way back.
        container.foregroundNetworkRevalidate(authenticated = true)
        assertEquals(1, count("GET /api/insights/coach/nudge-status"))
    }

    @Test
    fun `with the coach off nobody asks for his dot`() = onMain {
        modules = """{"coach":false}"""
        val container = container()
        container.moduleGate.load()
        container.foregroundNetworkRevalidate(authenticated = true)
        assertEquals(0, count("GET /api/insights/coach/nudge-status"))
        assertFalse(container.overview.coachNudgeStore.unread)
    }

    @Test
    fun `coming back reads the day again when it is old enough`() = onMain {
        val container = container()
        container.foregroundDashboardSummary()
        assertEquals(1, count("GET /api/dashboard/summary"))
        container.foregroundInsightsWarm()
        assertEquals(1, count("GET /api/daily/digest"))
        assertEquals(1, count("GET /api/insights/comprehensive"))
        assertTrue(container.overview.dailyDigestStore.digest != null)
        container.foregroundInsightsWarm()
        assertEquals("a moment later it is still the same day", 1, count("GET /api/daily/digest"))
    }

    /** The start page was read before anybody knew what the server can do: the morning must not wait until that read is old. */
    @Test
    fun `once the server lists the morning the start page is read again`() = onMain {
        val container = container()
        val day = container.overview.dailyDigestStore
        container.refreshServerCapabilitiesIfStale()
        day.refreshIfStale()
        assertTrue(day.presentation !is DailyDigestStore.Presentation.Morning)
        assertEquals(0, count("GET /api/daily/morning"))
        features = features + "daily.morning"
        container.refreshServerCapabilitiesAfterSignIn()
        assertEquals(1, count("GET /api/daily/morning"))
        assertTrue(day.presentation is DailyDigestStore.Presentation.Morning)
        assertTrue("and the medications with it", count("GET /api/medications") > 0)
    }

    /** The wait ends with the pass, the read goes on, and the sign-out ends that too. */
    @Test
    fun `the day of one account does not reach the next`() = onMain {
        val latch = CountDownLatch(1)
        held = latch
        val container = container()
        val pass = launch { container.foregroundInsightsWarm() }
        waitUntil("the day is asked for") { count("GET /api/daily/digest") == 1 }
        pass.cancelAndJoin()
        container.performFullLocalLogout(LogoutReason.userInitiated)
        latch.countDown()
        delay(500)
        assertNull(container.overview.dailyDigestStore.digest)
        assertFalse(container.overview.dailyDigestStore.isLoading)
    }

    // MARK: - The start

    @Test
    fun `a start reads ahead, and the scores of today stand there at once`() = onMain {
        container().overview.derivedInsightsStore.load()
        waitUntil("the answer is stored") { shelf.rowCount() > 0 }
        server.requests.clear()
        val container = container()
        container.warmCachesAfterLaunch()
        assertEquals(1, container.overview.derivedInsightsStore.metrics.size)
        waitUntil("everything is asked for") { server.requests.size >= 5 }
        delay(200)
        val expected = List(3) { "GET /api/measurements/series" } + listOf("GET /api/measurements", "GET /api/insights/comprehensive")
        assertEquals(expected.sorted(), server.asked.sorted())
    }

    // MARK: - Sharing

    @Test
    fun `every visit to the sharing begins with the saved profile`() = onMain {
        val overview = container().overview
        val first = overview.makeUnifiedSharingStore()
        first.load()
        assertEquals(setOf("PULSE"), first.chosen)
        first.toggle("WEIGHT")
        assertEquals(setOf("PULSE", "WEIGHT"), first.chosen)
        val second = overview.makeUnifiedSharingStore()
        second.load()
        assertEquals("not saved, so not there", setOf("PULSE"), second.chosen)
        assertEquals("asked anew", 2, count("GET /api/auth/me/report-selection"))

        overview.makeReportPracticeNameStore().setDraftFromUser("Practice")
        assertEquals("", overview.makeReportPracticeNameStore().draft)
    }

    @Test
    fun `with the area of the images off no report offers them`() = onMain {
        val container = container()
        val on = container.overview.makeUnifiedSharingStore().apply { load() }
        assertEquals(listOf("WEIGHT", "PULSE", "IMAGING_EXAMS"), on.vocabulary)
        container.moduleGate.applyDisabled(wireKey = "imaging")
        val off = container.overview.makeUnifiedSharingStore().apply { load() }
        assertEquals(listOf("WEIGHT", "PULSE"), off.vocabulary)
    }

    @Test
    fun `a report nobody waited for is not being made for ever`() = onMain {
        val overview = container().overview
        val store = overview.makeUnifiedSharingStore(form = UnifiedSharingStore.OutputForm.pdf).apply { load() }
        held = CountDownLatch(1)
        server.requests.clear()
        val page = launch { store.produce(overview.outputContext(locale = "en", isBackendReachable = true)) }
        waitUntil("the report is asked for") { server.requests.isNotEmpty() }
        assertEquals(UnifiedSharingStore.Outcome.Working, store.outcome)
        page.cancelAndJoin()
        assertEquals(UnifiedSharingStore.Outcome.Idle, store.outcome)
    }
}

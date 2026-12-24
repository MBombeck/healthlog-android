package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.CoachDefaultWindow
import dev.healthlog.android.models.InsightsPrivacyMode
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val coachDisabledKey = "hl.settings.coach.disabled"
private const val documents = "/api/auth/me/documents-auto-ai-read"
private const val insights = "/api/insights/settings"
private const val disable = "/api/auth/me/disable-coach"
private const val prefs = "/api/auth/me/coach-prefs"

/** From `AICoachSettingsStoreTests.swift` and `AICoachSettingsRepositoryCoachPrefsTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AICoachSettingsStoreTests {
    @get:Rule
    val server = TestServer()
    private val defaults = InMemoryUserDefaults()

    /** "GET /path" and what it answers. Everything else gets an empty object. */
    private val answers = mutableMapOf<String, Answer>()
    private val store by lazy { AICoachSettingsStore(AICoachSettingsRepository(World(server).api), defaults = defaults) }

    @Before
    fun answer() {
        server.answer = { answers["${it.method} ${it.url.encodedPath}"] ?: Answer.data("{}") }
    }

    private fun read(path: String, json: String) {
        answers["GET $path"] = Answer.data(json)
    }

    private fun written(path: String): List<JsonElement> =
        server.requests.filter { it.method != "GET" && it.url.encodedPath == path }.map { Json.parseToJsonElement(it.body?.utf8().orEmpty()) }

    private fun writes(): List<String> = server.asked.filter { !it.startsWith("GET ") }

    @Test
    fun loadHydratesBoth() = runBlocking {
        read(documents, """{"documentsAutoAiRead":true}""")
        read(insights, """{"privacyMode":"raw"}""")
        store.load()
        assertTrue(store.documentsAutoAiRead)
        assertEquals(InsightsPrivacyMode.raw, store.insightsPrivacyMode)
        assertTrue(store.didLoad)
        assertNull(store.error)
        store.clearOnLogout()
        assertFalse(store.documentsAutoAiRead)
        assertEquals(InsightsPrivacyMode.aggregated, store.insightsPrivacyMode)
        assertFalse(store.didLoad)
    }

    /** What this phone thought by itself is never written up: the first word belongs to the server. */
    @Test
    fun `reading writes nothing, whatever an older app left here`() = runBlocking {
        defaults.set(false, forKey = "hl.minicoach.enabled")
        defaults.set(false, forKey = CoachCadenceSuggestionsDefaultsKeys.enabled)
        read(disable, """{"disableCoach":false}""")
        read(prefs, """{"tone":"neutral"}""")
        store.load()
        assertFalse("off when it is missing", store.documentsAutoAiRead)
        assertEquals(false, store.coachDisabled)
        assertEquals("on when it is missing", true, store.reminderSuggestionsEnabled)
        // Changed on the web meanwhile: taken over and not sent back.
        read(disable, """{"disableCoach":true}""")
        read(prefs, """{"reminderSuggestions":{"enabled":false}}""")
        store.load()
        assertEquals(true, store.coachDisabled)
        assertEquals(false, store.reminderSuggestionsEnabled)
        assertTrue(defaults.bool(forKey = coachDisabledKey))
        assertFalse(defaults.bool(forKey = CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled))
        assertEquals(emptyList<String>(), writes())
        store.clearOnLogout()
        assertNull(store.coachDisabled)
        assertNull(store.reminderSuggestionsEnabled)
        assertFalse(defaults.contains(coachDisabledKey) || defaults.contains(CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled))
    }

    @Test
    fun tolerantLoad() = runBlocking {
        answers["GET $disable"] = Answer(500, """{"data":null,"error":"boom"}""")
        read(prefs, """{"tone":"neutral"}""")
        store.load()
        assertNull("nobody guesses", store.coachDisabled)
        assertFalse(defaults.contains(coachDisabledKey))
        assertEquals(true, store.reminderSuggestionsEnabled)
        assertTrue(defaults.bool(forKey = CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled))
    }

    @Test
    fun setDocumentsPersists() = runBlocking {
        answers["PATCH $documents"] = Answer.data("""{"documentsAutoAiRead":true}""")
        store.setDocumentsAutoAiRead(true)
        assertEquals(listOf(Json.parseToJsonElement("""{"documentsAutoAiRead":true}""")), written(documents))
        assertFalse(server.requests.single().headers["Idempotency-Key"].isNullOrEmpty())
        assertTrue(store.documentsAutoAiRead)
        assertFalse(store.isDocumentsWriteInFlight)
        assertNull(store.error)
    }

    @Test
    fun `a switch the server refuses goes back`() = runBlocking {
        read(prefs, """{"defaultWindow":"last7days"}""")
        read(disable, """{"disableCoach":false}""")
        store.load()
        store.loadCoachDefaultWindow()
        val refusal = Answer(422, """{"data":null,"error":"Invalid request"}""")
        for (request in listOf("PATCH $documents", "PUT $insights", "PATCH $disable", "PUT $prefs")) answers[request] = refusal
        store.setDocumentsAutoAiRead(true)
        assertNotNull(store.error)
        store.setInsightsPrivacyMode(InsightsPrivacyMode.raw)
        store.setCoachDisabled(true)
        store.setReminderSuggestionsEnabled(false)
        store.setCoachDefaultWindow(CoachDefaultWindow.allTime)
        assertNotNull(store.error)
        assertEquals(4, writes().toSet().size)
        assertFalse(store.documentsAutoAiRead)
        assertEquals(InsightsPrivacyMode.aggregated, store.insightsPrivacyMode)
        assertEquals(false, store.coachDisabled)
        assertFalse(defaults.bool(forKey = coachDisabledKey))
        assertEquals(true, store.reminderSuggestionsEnabled)
        assertEquals(CoachDefaultWindow.last7days, store.coachDefaultWindow)
    }

    @Test
    fun setInsightsPersists() = runBlocking {
        store.setInsightsPrivacyMode(InsightsPrivacyMode.raw)
        assertEquals(listOf("PUT $insights"), writes())
        assertEquals(listOf(Json.parseToJsonElement("""{"privacyMode":"raw"}""")), written(insights))
        assertEquals(InsightsPrivacyMode.raw, store.insightsPrivacyMode)
    }

    /** The switch opens and closes the module at once, by what the server made of it. */
    @Test
    fun `the switch of the coach moves its module`() = runBlocking {
        val gate = ModuleGate(modules = mapOf("coach" to true))
        val store = AICoachSettingsStore(AICoachSettingsRepository(World(server).api), defaults = defaults, moduleGate = gate)
        answers["PATCH $disable"] = Answer.data("""{"disableCoach":true}""")
        store.setCoachDisabled(true)
        assertEquals(listOf(Json.parseToJsonElement("""{"disableCoach":true}""")), written(disable))
        assertEquals(true, store.coachDisabled)
        assertEquals(false, gate.modules?.get("coach"))
    }

    // MARK: - The preferences are one object, and a PUT replaces all of it

    /** Reads [stored], switches the reminders off and gives what went out. */
    private suspend fun rewritten(stored: String): JsonElement {
        read(prefs, stored)
        store.setReminderSuggestionsEnabled(false)
        return written(prefs).last()
    }

    /** A follow-up switched off by the person would come back, if the key this app does not know stayed behind. */
    @Test
    fun `what this app does not know goes back as it came`() = runBlocking {
        val sent = rewritten(
            """
            {"tone":"warm","excludeMetrics":["bp"],"followUpChips":false,"futureBlock":{"mode":"x","weights":[1,2.5,null]},"updatedAt":"T0",
             "reminderSuggestions":{"enabled":true,"stopped":false,"dismissedCadences":["x"],"lastSuggestedAt":null}}
            """,
        )
        val wanted = """
            {"tone":"warm","excludeMetrics":["bp"],"followUpChips":false,"futureBlock":{"mode":"x","weights":[1,2.5,null]},"baseUpdatedAt":"T0",
             "reminderSuggestions":{"enabled":false,"stopped":false,"dismissedCadences":["x"],"lastSuggestedAt":null}}
        """
        assertEquals(Json.parseToJsonElement(wanted), sent)
        assertEquals(false, store.reminderSuggestionsEnabled)
    }

    /** A missing key means something else than an empty one. */
    @Test
    fun `what was missing stays missing`() = runBlocking {
        val sent = rewritten("""{"tone":"neutral"}""")
        val wanted = """
            {"tone":"neutral","reminderSuggestions":{"enabled":false,"stopped":false,"dismissedCadences":[],"lastSuggestedAt":null}}
        """
        assertEquals(Json.parseToJsonElement(wanted), sent)
    }

    @Test
    fun conflictRetryKeepsFreshFollowUpChips() = runBlocking {
        val puts = mutableListOf<String>()
        var reads = 0
        server.answer = { request ->
            if (request.method == "PUT") {
                puts += request.body?.utf8().orEmpty()
                if (puts.size == 1) Answer.refusal(409, "coach_prefs_conflict") else Answer.data("""{"tone":"warm","updatedAt":"T2"}""")
            } else {
                reads += 1
                // Another session switches the follow-ups off between the two reads.
                Answer.data(if (reads == 1) """{"tone":"warm","updatedAt":"T0"}""" else """{"tone":"warm","followUpChips":false,"updatedAt":"T1"}""")
            }
        }
        store.setReminderSuggestionsEnabled(false)
        val wanted = """
            {"tone":"warm","followUpChips":false,"baseUpdatedAt":"T1",
             "reminderSuggestions":{"enabled":false,"stopped":false,"dismissedCadences":[],"lastSuggestedAt":null}}
        """
        assertEquals(2, puts.size)
        assertEquals(Json.parseToJsonElement(wanted), Json.parseToJsonElement(puts.last()))
    }
}

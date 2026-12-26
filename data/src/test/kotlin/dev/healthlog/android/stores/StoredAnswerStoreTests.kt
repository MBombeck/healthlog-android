package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.AIProviderConfig
import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.DailyBriefing
import dev.healthlog.android.models.DailyBriefingRead
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.Greeting
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.NotificationPreferencesPayload
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.repositories.AIProviderRepository
import dev.healthlog.android.repositories.AnalyticsRepository
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.DerivedMetricsRepository
import dev.healthlog.android.repositories.InsightsRepository
import dev.healthlog.android.repositories.MeasurementReminderRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.NotificationsRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What a page shows of an earlier start once the server has answered with a refusal. Denied, the values go from the
 * page and from the phone. A server that is broken takes only what stands there without a word about its age.
 */
class StoredAnswerStoreTests : StoreTest() {
    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    /** [hint]: the page says that what it shows is old. */
    private class Page(val name: String, val key: CacheKey, val row: ByteArray, val hint: Boolean, val open: (World, SWRCoordinator) -> Pair<suspend () -> Unit, () -> Any?>)

    private val old = HLClock.now().minusSeconds(3 * 24 * 60 * 60)
    private val weight = Measurement(id = "m-1", kind = MetricKind.weight, recordedAt = old, value = MeasurementValue.Scalar(80.0))
    private val reminder = """[{"id":"r1","label":"Checkup","measurementType":"WEIGHT","intervalDays":30,"rrule":null,"endsOn":null,
        "origin":"VORSORGE","notifyHour":9,"location":null,"nextDueAt":"2027-01-15T08:00:00Z","lastSatisfiedAt":null,"enabled":true}]"""
    private val medication = encodeJSON(listOf(Medication(id = "med-1", name = "Lisinopril", dose = "10 mg", schedule = MedicationSchedule(entries = emptyList()))))

    private val pages: List<Page>
        get() = listOf(
            Page("readings", CacheKey.MeasurementsRecent(400), encodeJSON(listOf(weight)), hint = false) { world, swr ->
                MeasurementsStore(MeasurementsRepository(world.api, swr = swr, outbox = world.outbox), swr = swr).let { store ->
                    suspend { store.load(limit = 400) } to { store.recent.firstOrNull() }
                }
            },
            Page("reminders", CacheKey.MeasurementReminders, encodeJSON(decodeJSON<List<MeasurementReminderRow>>(reminder.encodeToByteArray())), hint = false) { world, swr ->
                MeasurementRemindersStore(MeasurementReminderRepository(world.api), swr).let { store -> suspend { store.load() } to { store.reminders.firstOrNull() } }
            },
            DashboardStore(DashboardRepository(world.api)).let { it.dashboardSummaryKey }.let { key ->
                val row = DashboardSummary(Greeting("Hello", old), ComplianceSnapshot(2, 1), metrics = emptyList())
                Page("overview", key, encodeJSON(row), hint = false) { world, swr ->
                    DashboardStore(DashboardRepository(world.api), swr).let { store -> suspend { store.load() } to { store.summary } }
                }
            },
            Page("score", CacheKey.HealthScore, encodeJSON(HealthScore(score = 70, band = null, delta = null)), hint = false) { world, swr ->
                HealthScoreStore(AnalyticsRepository(world.api), swr).let { store -> suspend { store.load() } to { store.score } }
            },
            Page(
                "briefing", CacheKey.DailyBriefing(MedicationDayKey.string(HLClock.now(), HLClock.zone())),
                encodeJSON(DailyBriefingRead(AIInsightResponse(summary = "Fine", dailyBriefing = DailyBriefing(paragraph = "Fine")))), hint = false,
            ) { world, swr ->
                DailyBriefingStore(InsightsRepository(world.api), swr).let { store -> suspend { store.load(force = true) } to { store.response } }
            },
            Page("medications", CacheKey.MedicationsList, medication, hint = true) { world, swr ->
                MedicationsStore(MedicationsRepository(world.api, world.outbox, swr), swr).let { store -> suspend { store.load() } to { store.medications.firstOrNull() } }
            },
            Page("profile", CacheKey.UserProfile, encodeJSON(UserProfile(username = "u")), hint = true) { world, swr ->
                SettingsStore(SettingsRepository(world.api), InMemoryUserDefaults(), swr, AuthenticatedSessionLeaseRegistry().apply { activate(ownerID = "hermetic-user") }, userIDProvider = { "hermetic-user" })
                    .let { store -> suspend { store.load() } to { store.profile } }
            },
            Page("AI provider", CacheKey.AiProviderConfig, encodeJSON(AIProviderConfig(provider = "LOCAL")), hint = true) { world, swr ->
                AIProviderStore(AIProviderRepository(world.api), swr).let { store -> suspend { store.load() } to { store.config } }
            },
            Page("notifications", CacheKey.NotificationsPreferences, encodeJSON(NotificationPreferencesPayload(emptyList(), emptyList(), listOf("MOOD_REMINDER"))), hint = true) { world, swr ->
                NotificationsStore(NotificationsRepository(world.api), swr, InMemoryUserDefaults()).let { store -> suspend { store.load() } to { store.payload } }
            },
            Page("layout", CacheKey.DashboardWidgetLayout, encodeJSON(DashboardWidgetLayout(widgets = emptyList())), hint = true) { world, swr ->
                DashboardLayoutStore(DashboardRepository(world.api), swr, InMemoryUserDefaults(mapOf(DashboardLayoutStore.defaultsMigrationKey to true)))
                    .let { store -> suspend { store.load() } to { store.layout.takeIf { it != DashboardWidgetLayout.default } } }
            },
        )

    private val html = "<html><body>404 page not found</body></html>"

    private suspend fun shelf(page: Page) = SWRCache.makeInMemory(context).also { it.write(page.key, page.row, at = old) }

    private suspend fun shows(page: Page, shelf: SWRCache, world: World = World(server)): Boolean {
        val (load, shown) = page.open(world, SWRCoordinator(shelf, Online))
        load()
        return shown() != null
    }

    @Test
    fun `what the server denies goes from the page and from the phone`() = onMain {
        val wrong = mutableListOf<String>()
        for (status in listOf(403, 404)) {
            // Before 1.43.7 the server gave no code.
            server.answer = { if (status == 404) Answer(404, """{"data":null,"error":"no"}""") else Answer.refusal(status, "http.refused") }
            for (page in pages) {
                val shelf = shelf(page)
                if (shows(page, shelf)) wrong += "${page.name}: shown after $status"
                if (shelf.readPayload(page.key) != null) wrong += "${page.name}: stored after $status"
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `a broken server leaves old values only where the page says that they are old`() = onMain {
        val wrong = mutableListOf<String>()
        // A refusal in another form is a proxy's, while the server starts anew.
        for (answer in listOf(Answer(500, """{"data":null,"error":"boom"}"""), Answer(502, html), Answer(404, html), Answer(403, html), Answer(404), Answer(404, """{"error":"no"}"""))) {
            server.answer = { answer }
            for (page in pages) {
                val shelf = shelf(page)
                if (shows(page, shelf) != page.hint) wrong += "${page.name}: hint ${page.hint} after $answer"
                if (shelf.readPayload(page.key) == null) wrong += "${page.name}: gone from the phone after $answer"
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `where nobody answers every page shows what the phone has`() = onMain {
        val worlds = pages.associate { it.name to World(server) }
        server.stop()
        val wrong = pages.filterNot { shows(it, shelf(it), worlds.getValue(it.name)) }.map { it.name }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** An empty list is an answer: nothing of the medications is left on the page, and nothing of today's doses. */
    @Test
    fun `denied medications leave no doses either`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        val swr = SWRCoordinator(shelf, Online)
        val store = MedicationsStore(MedicationsRepository(world.api, world.outbox, swr), swr)
        shelf.write(CacheKey.MedicationsList, medication, at = old)
        val row = """[{"id":"intake-1","medicationId":"med-1","scheduledAt":"${HLClock.now()}","status":"pending"}]"""
        shelf.write(store.todayIntakesKey, row.encodeToByteArray(), at = HLClock.now().minusSeconds(600))
        server.answer = { Answer.refusal(403, "auth.forbidden") }
        store.load(force = true)
        assertEquals(emptyList<Any>(), store.medications)
        assertEquals(emptyList<Any>(), store.todayIntakes)
        assertNull(shelf.readPayload(store.todayIntakesKey))
    }

    private val derived = """
        {"metrics":{"COINCIDENT_DEVIATION":{"metric":"COINCIDENT_DEVIATION","status":"ok","value":{"score":1},
          "coverage":{"requiredInputs":1,"presentInputs":1,"historyDays":30,"missing":[]},"confidence":null,"reason":null,
          "provenance":{"inputs":["RESTING_HEART_RATE"],"source":"DAY","windowDays":30,"computedAt":"2026-12-24T06:00:00.000Z"}}}}
    """

    /** The scores have no line about their age, so a refusal and a broken server both take them. */
    @Test
    fun `stored scores stand only while nobody answers`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        fun store(world: World = World(server)) = DerivedInsightsStore(DerivedMetricsRepository(world.api, SWRCoordinator(shelf, Online)))
        for (status in listOf(403, 404, 500)) {
            server.answer = { Answer.data(derived) }
            store().load(force = true)
            val restarted = store()
            restarted.restoreFromCache()
            assertEquals("stored", 1, restarted.metrics.size)
            server.answer = { Answer(status, """{"data":null,"error":"no"}""") }
            restarted.load(force = true)
            assertEquals("$status", 0, restarted.metrics.size)
        }
        server.answer = { Answer.data(derived) }
        store().load(force = true)
        val alone = store()
        alone.restoreFromCache()
        server.stop()
        alone.load(force = true)
        assertEquals("nobody answered", 1, alone.metrics.size)
    }
}

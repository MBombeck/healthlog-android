package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingCatalog
import dev.healthlog.android.repositories.CycleRepository
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.MoodRelationsRepository
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.MoodTagCatalogRepository
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.CycleGate
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stores of mood, mental health and cycle, each filled in every field and then like a new one. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WellbeingLogoutTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val running = "true only while a request runs, and the one who started it takes it back"

    @Before
    fun useMain() {
        Dispatchers.setMain(main)
        // An answer to /api/version of a server that hands out its questions.
        UserDefaults.standard.set(listOf(QuestionnaireWordingRepository.capability), forKey = KnownServerVersion.capabilitiesDefaultsKey)
    }

    @After
    fun releaseMain() {
        QuestionnaireWordingCatalog.forget()
        UserDefaults.standard.removeObject(forKey = KnownServerVersion.capabilitiesDefaultsKey)
        letGoOfMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    @Test
    fun moodStore() {
        var down = false
        var away = false
        server.answer = {
            when {
                down -> Answer.refusal(422, "mood")
                away -> Answer(503)
                it.url.encodedPath == "/api/mood/analytics" -> Answer.data("""{"entries":[{"date":"2026-12-22","score":3.5,"samples":2}],"summary":{}}""")
                it.method == "GET" -> Answer.data("""{"entries":[$MOOD],"meta":{"total":1}}""")
                else -> Answer.data(MOOD)
            }
        }
        assertClearsEverything(
            create = { World(server).let { MoodStore(MoodRepository(it.api, it.outbox)) } },
            fill = {
                onMain {
                    it.load()
                    it.loadDailySeries()
                    val known = it.entries.first()
                    away = true
                    it.log(score = 3, tags = emptyList(), note = null)
                    away = false
                    it.update(known, score = 4, tags = emptyList(), recordedAt = known.recordedAt)
                    down = true
                    it.load()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running,
                "entriesRevision" to "counts every change of the entries, the clear itself moves it",
                "onEntriesDidChange" to "set once by the container, holds nothing of an account",
                "onLogged" to "set once by the container, holds nothing of an account",
            ),
        )
    }

    @Test
    fun moodRelationsStore() {
        server.answer = {
            Answer.data("""{"tagInfluence":{"flat":[],"structured":[]},"stability":{"score":78,"stdDev":0.6,"band":"steady","days":30},"stabilityWindowDays":30}""")
        }
        assertClearsEverything(
            create = { MoodRelationsStore(MoodRelationsRepository(World(server).api)) },
            fill = {
                onMain {
                    it.load()
                    it.loadStability(days = 30)
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "loadFailed" to "true only while there is no answer, so never beside one"),
        )
    }

    @Test
    fun moodTagCatalogStore() {
        server.answer = { Answer.data("""{"categories":[{"key":"mine","labelKey":null,"icon":"Leaf","tags":[{"key":"custom:a","label":"Garden","custom":true}]}]}""") }
        assertClearsEverything(
            create = { MoodTagCatalogStore(MoodTagCatalogRepository(World(server).api)) },
            fill = { onMain { it.load() } },
            clear = { it.clearOnLogout() },
        )
    }

    @Test
    fun moodTagManagementStore() {
        var down = false
        server.answer = {
            when {
                down -> Answer.refusal(422, "mood.tags")
                it.url.encodedPath == "/api/mood/tags/layout" -> Answer.data("""{"groupOrder":["mine"],"placements":{"mine":[]},"updatedAt":"2026-12-20T08:00:00.000Z"}""")
                else -> Answer.data("""{"categories":[{"key":"mine","labelKey":null,"label":"Mine","icon":"Leaf","custom":true,"tags":[]}]}""")
            }
        }
        assertClearsEverything(
            create = { MoodTagManagementStore(MoodTagCatalogRepository(World(server).api)) },
            fill = {
                onMain {
                    it.load()
                    down = true
                    it.createGroup(label = "Other", icon = null)
                    it.load()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isMutating" to running),
        )
    }

    @Test
    fun mentalHealthStore() {
        var down = false
        server.answer = {
            when {
                down -> Answer.refusal(422, "mentalHealth")
                it.method == "POST" -> Answer.data("""{"assessment":$CHECK,"actionThreshold":10,"crisis":null}""")
                else -> Answer.data("""{"assessments":[$CHECK],"trends":[$TREND]}""")
            }
        }
        assertClearsEverything(
            create = {
                World(server).let { MentalHealthStore(MentalHealthRepository(it.api, it.outbox), QuestionnaireWordingRepository(it.api), currentLanguage = { AppLanguage.de }) }
            },
            fill = {
                onMain {
                    // A result, then the next questionnaire begun and answered.
                    it.begin(MentalHealthInstrument.gad7)
                    it.startQuestions()
                    repeat(MentalHealthInstrument.gad7.itemCount) { index -> it.setAnswer(1, at = index) }
                    it.submit()
                    it.begin(MentalHealthInstrument.phq9)
                    it.setAnswer(1, at = 0)
                    it.answerFunctional(1)
                    it.beginDetail(MentalHealthInstrument.gad7)
                    it.loadDetail(MentalHealthInstrument.gad7)
                    down = true
                    it.load()
                    it.loadDetail(MentalHealthInstrument.gad7)
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "isReloading" to running, "isSubmitting" to running, "isDetailLoading" to running,
                "result" to "gone once the next check-in begins, and checked by the store's own code",
                "activeInstrument" to "the first one, which the next check-in replaces",
                "showsEnglishOriginal" to "only while a translation of ours is shown, and taken back with the check-in",
            ),
        )
    }

    @Test
    fun cycleStore() {
        var down = false
        var isSilent = false
        UserDefaults.standard = InMemoryUserDefaults()
        server.answer = {
            val path = it.url.encodedPath
            when {
                isSilent -> Answer(503)
                down -> Answer.refusal(422, "cycle")
                path == "/api/cycle/calendar" -> Answer.data(CALENDAR)
                path == "/api/cycle/cycles" -> Answer.data("""{"cycles":[{"id":"cycle-1","startDate":"2026-12-12"}],"stats":{"avgLengthDays":28,"regularity":"REGULAR"}}""")
                path == "/api/cycle/insights" -> Answer.data("""{"rows":[],"symptomPatterns":[],"windowDays":180,"cyclesObserved":4}""")
                path == "/api/cycle/symptoms/custom" -> Answer.data("""{"symptoms":[{"key":"custom:warm","label":"Warm hands","isActive":true,"custom":true}]}""")
                path == "/api/cycle/period" -> Answer.data("""{"action":"start","startDate":"2026-12-12","absorbed":{"cycleId":"cycle-2","startDate":"2026-12-14"}}""")
                else -> Answer.data("""{"goal":"GENERAL_HEALTH","predictionEnabled":true,"secondarySymptom":"MUCUS"}""")
            }
        }
        assertClearsEverything(
            create = {
                val world = World(server)
                val online = object : ReachabilityProviding {
                    override val isOnlineStream = MutableStateFlow(true)
                    override suspend fun isCurrentlyOnline() = true
                }
                val cache = SWRCoordinator(SWRCache.makeInMemory(context), online)
                val settings = SettingsStore(SettingsRepository(world.api), InMemoryUserDefaults(), cache, AuthenticatedSessionLeaseRegistry(), userIDProvider = { "hermetic-user" })
                val gate = ModuleGate(ModuleGateRepository(world.api))
                gate.apply(mapOf("cycle" to true))
                CycleStore(CycleRepository(world.api, world.outbox), CycleGate(settings, gate))
            },
            fill = {
                onMain {
                    isSilent = true
                    it.purgeAll()
                    isSilent = false
                    it.setPeriod(CyclePeriodRequest(CyclePeriodAction.start, date = "2026-12-12", loggedAt = "2026-12-12T08:00:00Z"))
                    it.showMonth(HLClock.now())
                    it.loadCustomSymptoms()
                    it.loadInsights()
                    it.declineFlowReconciliation("2026-12-20")
                    down = true
                    it.load()
                    it.loadInsights(force = true)
                    it.createCustomSymptom("Cold feet")
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "isLoadingCustomSymptoms" to running, "isLoadingInsights" to running,
                "isDisabled" to "true only for an account without the cycle, which then has nothing else",
                "insights" to "gone once a later read fails, and checked by the store's own code",
                "predictionProvenance" to "follows the prediction", "offlinePrediction" to "stands in only while the server has no forecast",
                "verdictIsRestored" to "true while the stored verdict is shown",
                "prediction" to "follows the calendar",
            ),
        )
        // The mark of the wipe nobody answered stays for its account.
        UserDefaults.standard = InMemoryUserDefaults()
    }

    private companion object {
        const val MOOD = """{"id":"mood-1","mood":"GUT","tags":[],"moodLoggedAt":"2026-12-23T06:00:00.000Z","droppedTagKeys":["gone"]}"""
        const val CHECK = """{"id":"check-1","instrument":"GAD7","locale":"de","version":"1","totalScore":7,"severityBand":"mild","item9Flagged":false,"takenAt":"2026-12-22T09:00:00.000Z","createdAt":"2026-12-22T09:00:01.000Z"}"""
        const val TREND = """{"instrument":"GAD7","n":1,"threshold":4,"first":{"score":7,"takenAt":"2026-12-22T09:00:00.000Z"},"latest":{"score":7,"takenAt":"2026-12-22T09:00:00.000Z"}}"""
        const val CALENDAR = """{"profile":{"goal":"GENERAL_HEALTH","rawChartMode":false,"predictionEnabled":true,"cyclesObserved":4},
            "prediction":{"method":"CALENDAR","nextPeriodStart":"2027-01-09","nextPeriodStartLow":"2027-01-07","nextPeriodStartHigh":"2027-01-11","ovulationConfirmed":false,"confidence":0.7,"cyclesObserved":4,"stillLearning":false,"disclaimer":""},
            "verdict":{"state":"IN_CYCLE","dayOfCycle":12,"cycleLength":28,"phase":"FOLLICULAR","spans":[],"daysUntilNext":17},"days":[{"date":"2026-12-22"}],"meta":{"generatedAt":"2026-12-23T07:59:00.000Z"}}"""
    }
}

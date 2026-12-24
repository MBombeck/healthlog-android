package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import dev.healthlog.android.util.AppLanguage
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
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

/**
 * Transferred from HealthLogTests/Stores/MentalHealthStoreTests.swift: whoever
 * answers the ninth question of the PHQ-9 with anything but "not at all" sees
 * the numbers to call, whatever becomes of the request.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MentalHealthStoreTests {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val locale = Locale.getDefault()
    private val flagged = listOf(1, 2, 1, 2, 1, 2, 1, 2, 3)

    @Before
    fun useMain() {
        Dispatchers.setMain(main)
        Locale.setDefault(Locale.GERMANY)
    }

    @After
    fun releaseMain() {
        Locale.setDefault(locale)
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private class Bench(val store: MentalHealthStore, val outbox: OutboxQueue)

    private fun bench(language: AppLanguage = AppLanguage.de) = World(server).let {
        Bench(MentalHealthStore(MentalHealthRepository(it.api, it.outbox), QuestionnaireWordingRepository(it.api), currentLanguage = { language }), it.outbox)
    }

    private suspend fun MentalHealthStore.answer(items: List<Int>, instrument: MentalHealthInstrument = MentalHealthInstrument.phq9) {
        begin(instrument)
        items.forEachIndexed { index, value -> setAnswer(value, at = index) }
        submit()
    }

    private fun saved(total: Int, band: String, flagged: Boolean, crisis: String = "null") = Answer(
        201,
        """{"data":{"assessment":{"id":"check-1","instrument":"PHQ9","locale":"en","version":"standard","totalScore":$total,"severityBand":"$band","item9Flagged":$flagged,
            "crisisShownAt":null,"takenAt":"2026-06-28T08:00:00.000Z","createdAt":"2026-06-28T08:00:00.000Z"},"actionThreshold":10,"crisis":$crisis},"error":null}""",
    )

    private fun row(id: String, instrument: String, total: Int, band: String) =
        """{"id":"$id","instrument":"$instrument","locale":"en","version":"standard","totalScore":$total,"severityBand":"$band","item9Flagged":false,"crisisShownAt":null,
            "takenAt":"2026-07-20T09:00:00.000Z","createdAt":"2026-07-20T09:00:00.000Z"}"""

    private fun answerWith(answer: Answer) {
        server.answer = { if (it.method == "POST") answer else Answer.data("""{"assessments":[]}""") }
    }

    @Test
    fun crisisFromServerData() = onMain {
        answerWith(saved(2, "minimal", flagged = true, crisis = """{"emergencyNumber":"911","resources":[{"id":"lifeline988","contacts":["988"]}]}"""))
        val store = bench(AppLanguage.en).store
        store.answer(List(8) { 0 } + 2)
        assertEquals(MentalHealthStore.Phase.result, store.phase)
        val result = checkNotNull(store.result)
        assertTrue(result.item9Flagged)
        assertTrue(result.serverDerived)
        // The set of the server, not the one of the app.
        assertEquals("911", result.crisis?.emergencyNumber)
        assertEquals(listOf("lifeline988"), result.crisis?.resources?.map { it.id })
    }

    @Test
    fun crisisFromFallbackOnDeploySkew() = onMain {
        answerWith(saved(1, "minimal", flagged = true))
        val store = bench().store
        store.answer(List(8) { 0 } + 1)
        assertEquals("112", store.result?.crisis?.emergencyNumber)
        assertTrue(store.result?.crisis?.resources.orEmpty().any { it.id == "telefonSeelsorge" })
    }

    @Test
    fun noCrisisWhenItem9Zero() = onMain {
        answerWith(saved(15, "modSevere", flagged = false))
        val store = bench().store
        store.answer(listOf(3, 3, 3, 3, 3, 0, 0, 0, 0))
        val result = checkNotNull(store.result)
        assertFalse(result.item9Flagged)
        assertNull(result.crisis)
        assertTrue(result.showConsiderProfessional)
    }

    @Test
    fun noItemLeakInError() = onMain {
        answerWith(Answer(422, """{"error":"validation failed","data":null}"""))
        val store = bench(AppLanguage.en).store
        store.answer(listOf(3, 2, 3, 2, 3, 2, 3, 2, 0))
        assertEquals(MentalHealthStore.Phase.form, store.phase)
        assertFalse("3, 2, 3" in store.lastError.orEmpty())
        assertFalse("[3,2,3" in store.lastError.orEmpty())
    }

    private fun crisisShownAfter(answer: Answer, waiting: Int) = onMain {
        answerWith(answer)
        val bench = bench()
        val store = bench.store
        store.answer(flagged)
        assertEquals(MentalHealthStore.Phase.result, store.phase)
        val result = checkNotNull(store.result)
        assertTrue(result.item9Flagged)
        assertFalse(result.serverDerived)
        assertTrue(result.crisis?.resources.orEmpty().any { it.id == "telefonSeelsorge" })
        assertEquals(List(waiting) { OutboxKind.createMentalHealthAssessment }, bench.outbox.snapshot().map { it.kind })
        assertFalse("1, 2, 1" in store.lastError.orEmpty())
    }

    @Test
    fun crisisOnUploadFailure() = crisisShownAfter(Answer(503, "{}"), waiting = 1)

    @Test
    fun crisisOnDecodingFailure() = crisisShownAfter(Answer(201, """{"data":{"unexpected":"shape"},"error":null}"""), waiting = 0)

    @Test
    fun crisisOnServer4xxFailure() = crisisShownAfter(Answer(422, """{"error":"validation failed","data":null}"""), waiting = 0)

    @Test
    fun sciOfflineContract() = onMain {
        answerWith(Answer(503, "{}"))
        val store = bench().store
        store.begin(MentalHealthInstrument.sci)
        assertEquals(List(8) { -1 }, store.answers)
        store.setAnswer(5, at = 0)
        assertEquals("no answer above the scale", -1, store.answers[0])
        store.answer(List(8) { 2 }, MentalHealthInstrument.sci)
        val result = checkNotNull(store.result)
        assertEquals(16, result.totalScore)
        assertEquals("belowThreshold", result.severityBand)
        assertTrue(result.showConsiderProfessional)
        assertNull(result.crisis)
    }

    @Test
    fun optionalFunctionalFollowUp() = onMain {
        val store = bench(AppLanguage.en).store
        store.begin(MentalHealthInstrument.phq9)
        store.answers.indices.forEach { store.setAnswer(0, at = it) }
        assertTrue(store.isComplete)
        store.answerFunctional(2)
        assertEquals(2, store.functionalDifficulty)
        store.answerFunctional(null)
        assertNull(store.functionalDifficulty)
        store.begin(MentalHealthInstrument.gad7)
        store.answers.indices.forEach { store.setAnswer(0, at = it) }
        assertTrue(store.isComplete)
        store.answerFunctional(2)
        assertNull(store.functionalDifficulty)
    }

    @Test
    fun detailSeedsOfflineHistoryAndAsksForItsInstrument() = onMain {
        server.answer = {
            Answer.data(
                if (it.url.queryParameter("instrument") == null) {
                    """{"assessments":[${row("sci-new", "SCI", 22, "aboveThreshold")},${row("phq", "PHQ9", 4, "minimal")},${row("sci-old", "SCI", 16, "belowThreshold")}]}"""
                } else {
                    """{"assessments":[${row("remote", "SCI", 24, "aboveThreshold")}]}"""
                },
            )
        }
        val store = bench(AppLanguage.en).store
        store.load()
        store.beginDetail(MentalHealthInstrument.sci)
        assertEquals(listOf("sci-new", "sci-old"), store.detailHistory.map { it.id })
        assertFalse(store.isDetailLoading)
        assertNull(store.detailError)
        store.loadDetail(MentalHealthInstrument.sci)
        assertEquals(listOf("remote"), store.detailHistory.map { it.id })
        assertEquals("SCI", server.requests.last().url.queryParameter("instrument"))
        assertFalse(store.isDetailLoading)
    }
}

package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.cycle.CyclePhaseValue
import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import dev.healthlog.android.models.cycle.CycleVerdictState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CycleVerdictStoreTests.swift: the server says where somebody stands, and without it the last word stands, dated. */
class CycleVerdictStoreTests : WellbeingStoreTest() {
    private fun verdict(until: Int) = """{"state":"IN_CYCLE","dayOfCycle":9,"cycleLength":28,"phase":"FOLLICULAR","spans":[{"phase":"MENSTRUAL","fraction":0.18},
        {"phase":"FOLLICULAR","fraction":0.82}],"cycleStartDate":"2026-11-22","daysUntilNext":$until,"fertileWindow":{"start":null,"end":null,"active":false}}"""

    private fun answer(verdict: String, generatedAt: Instant?) =
        answerCycle(calendar = ""","verdict":$verdict""" + (generatedAt?.let { ""","meta":{"generatedAt":"$it"}""" } ?: ""))

    @Test
    fun serverVerdictIsCanonical() = onMain {
        answer(verdict(until = 20), now.minusSeconds(1_200))
        val store = cycleStore()
        store.load()
        val snapshot = checkNotNull(store.verdict)
        assertEquals(CycleVerdictState.inCycle, snapshot.verdict.stateValue)
        assertEquals(9, snapshot.verdict.dayOfCycle)
        assertEquals(CyclePhaseValue.follicular, snapshot.verdict.phaseValue)
        assertEquals("the time of the answer, not of its arrival", now.minusSeconds(1_200), snapshot.asOf)
        assertFalse(store.verdictIsRestored)
    }

    @Test
    fun serverWithoutVerdictClaimsNothing() = onMain {
        answer("null", generatedAt = null)
        val store = cycleStore()
        store.load()
        assertNull(store.verdict)
        assertFalse(store.verdictIsRestored)
    }

    /** A second store, as after a new start of the app, while the server is gone. */
    private suspend fun afterRestart(until: Int, generatedAt: Instant): CycleStore {
        val swr = cache()
        answer(verdict(until), generatedAt)
        cycleStore(cycleRepository(swr)).load()
        server.answer = { Answer(503) }
        // Another stretch of the calendar, so that no stored one answers.
        return cycleStore(cycleRepository(swr)).apply { showMonth(Instant.parse("2025-06-10T10:00:00Z")) }
    }

    @Test
    fun offlineRestoresStoredVerdict() = onMain {
        val store = afterRestart(until = 20, generatedAt = now.minusSeconds(3_600))
        assertEquals(9, store.verdict?.verdict?.dayOfCycle)
        assertTrue(store.verdictIsRestored)
        assertNull(store.calendar)
        assertNotEquals(CyclePredictionProvenance.server, store.predictionProvenance)
    }

    @Test
    fun `what the server denies is no verdict, on the page and on the phone`() = onMain {
        for (denial in listOf(Answer.refusal(403, "auth.forbidden"), Answer.refusal(404, "http.not_found"), Answer.refusal(403, "cycle.disabled"))) {
            val swr = cache()
            answer(verdict(20), now.minusSeconds(3_600))
            cycleStore(cycleRepository(swr)).load()
            server.answer = { denial }
            val store = cycleStore(cycleRepository(swr))
            store.showMonth(Instant.parse("2025-06-10T10:00:00Z"))
            assertNull("$denial", store.verdict)
            assertNull("$denial", store.calendar)
            assertNull("$denial", store.prediction)
            assertNull("$denial", cycleRepository(swr).storedVerdict())
        }
    }

    @Test
    fun expiredStoredVerdictIsDropped() = onMain {
        val store = afterRestart(until = 2, generatedAt = now.minusSeconds(9 * 86_400L))
        assertNull(store.verdict)
        assertFalse(store.verdictIsRestored)
    }
}

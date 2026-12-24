package dev.healthlog.android.stores

import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CyclePredictionProvenanceTests.swift. */
class CyclePredictionProvenanceTests : WellbeingStoreTest() {
    @Test
    fun serverPredictionIsCanonical() = onMain {
        answerCycle(
            calendar = ""","prediction":{"method":"CALENDAR","nextPeriodStart":"2026-12-27","nextPeriodStartLow":"2026-12-25","nextPeriodStartHigh":"2026-12-29","fertileWindowStart":null,
                "fertileWindowEnd":null,"predictedOvulation":null,"ovulationConfirmed":false,"confidence":0.3,"cyclesObserved":3,"stillLearning":false,"disclaimer":"Said by the server"}""",
        )
        val store = cycleStore()
        store.load()
        assertEquals(CyclePredictionProvenance.server, store.predictionProvenance)
        assertEquals("2026-12-27" to "2026-12-29", store.prediction?.let { it.nextPeriodStart to it.nextPeriodStartHigh })
        assertEquals("Said by the server", store.prediction?.disclaimer)
        assertNull(store.offlinePrediction)
    }

    /** It shows the period only: no fertile day is claimed from what the phone calculated. */
    @Test
    fun offlineFallbackRendersAndIsLabelled() = onMain {
        answerCycle()
        val store = cycleStore()
        store.load()
        assertEquals(CyclePredictionProvenance.onDevice, store.predictionProvenance)
        val shown = checkNotNull(store.prediction)
        val calculated = checkNotNull(store.offlinePrediction)
        assertEquals(
            listOf(calculated.nextPeriodStart, calculated.nextPeriodStartLow, calculated.nextPeriodStartHigh, calculated.cyclesObserved, calculated.stillLearning),
            listOf(shown.nextPeriodStart, shown.nextPeriodStartLow, shown.nextPeriodStartHigh, shown.cyclesObserved, shown.stillLearning),
        )
        assertTrue(shown.nextPeriodStart.isNotEmpty() && shown.disclaimer.isEmpty())
        assertNull(shown.fertileWindowStart)
        assertNull(shown.predictedOvulation)
    }

    @Test
    fun noHistoryNoPrediction() = onMain {
        answerCycle(starts = emptyList())
        val store = cycleStore()
        store.load()
        assertNull(store.prediction)
        assertNull(store.predictionProvenance)
        assertNull(store.offlinePrediction)
    }

    @Test
    fun declinedSetLifecycle() = onMain {
        answerCycle()
        val store = cycleStore()
        store.load()
        assertTrue(store.flowReconciliationDeclined.isEmpty())
        store.declineFlowReconciliation("2026-05-21")
        assertEquals(setOf("2026-05-21"), store.flowReconciliationDeclined)
        store.clearOnLogout()
        assertTrue(store.flowReconciliationDeclined.isEmpty())
        assertNull(store.predictionProvenance)
    }
}

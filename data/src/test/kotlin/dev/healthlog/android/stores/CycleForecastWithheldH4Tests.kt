package dev.healthlog.android.stores

import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CycleForecastWithheldH4Tests.swift: a forecast the server withholds is not made up here. */
class CycleForecastWithheldH4Tests : WellbeingStoreTest() {
    private fun assertNoForecast() = onMain {
        val store = cycleStore()
        store.load()
        assertNull(store.lastError)
        assertNull(store.prediction)
        assertNull(store.predictionProvenance)
        assertNull(store.offlinePrediction)
    }

    @Test
    fun predictionOff() {
        answerCycle(profile = """"rawChartMode":false,"predictionEnabled":false""")
        assertNoForecast()
    }

    @Test
    fun rawChart() {
        answerCycle(profile = """"rawChartMode":true,"predictionEnabled":true""")
        assertNoForecast()
    }

    @Test
    fun pregnancyPaused() {
        answerCycle(calendar = ""","pregnancy":{"storedState":"PREGNANT","state":"PREGNANT","predictionsPaused":true,"lapsed":false}""")
        assertNoForecast()
    }

    @Test
    fun fallbackStillRuns() = onMain {
        answerCycle(calendar = ""","pregnancy":{"storedState":null,"state":null,"predictionsPaused":false,"lapsed":false}""")
        val store = cycleStore()
        store.load()
        assertEquals(CyclePredictionProvenance.onDevice, store.predictionProvenance)
        assertNotNull(store.prediction)
    }
}

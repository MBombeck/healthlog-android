package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.cycle.CalendarDayDTO
import dev.healthlog.android.models.cycle.CycleMaturity
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/CycleMaturityGateTests.swift. */
class CycleMaturityGateTests : WellbeingTest() {
    private val fertileDay: CalendarDayDTO = hlJson.decodeFromString(
        """{"date":"2026-06-14","phase":"OVULATORY","isPredictedPeriod":false,"isFertileWindow":true,"isPredictedOvulation":true,"isPeriodLogged":false,"flow":null,
            "hasSymptoms":true,"confidence":0.2,"basalBodyTempC":null,"ovulationTest":null,"cervicalMucus":null}""",
    )

    private fun prediction(cyclesObserved: Int, stillLearning: Boolean): CyclePredictionDTO = hlJson.decodeFromString(
        """{"method":"CALENDAR","nextPeriodStart":"2026-06-29","nextPeriodStartLow":"2026-06-27","nextPeriodStartHigh":"2026-07-01","fertileWindowStart":"2026-06-09",
            "fertileWindowEnd":"2026-06-15","predictedOvulation":"2026-06-14","ovulationConfirmed":false,"confidence":0.2,"cyclesObserved":$cyclesObserved,
            "stillLearning":$stillLearning,"disclaimer":""}""",
    )

    @Test
    fun showsFertilityByCount() {
        assertEquals(3, CycleMaturity.minCyclesForFertility)
        assertEquals(listOf(false, false, false, true, true), (0..4).map { CycleMaturity.showsFertility(cyclesObserved = it) })
    }

    @Test
    fun stillLearningWins() {
        assertFalse(CycleMaturity.showsFertility(cyclesObserved = 9, stillLearning = true))
        assertTrue(CycleMaturity.showsFertility(cyclesObserved = 9, stillLearning = false))
        assertFalse(CycleMaturity.showsFertility(cyclesObserved = 1, stillLearning = false))
    }

    @Test
    fun inverse() {
        assertTrue(CycleMaturity.suppressFertility(cyclesObserved = 1))
        assertFalse(CycleMaturity.suppressFertility(cyclesObserved = 3))
    }

    @Test
    fun summaryFollowsTheGate() {
        val learning = prediction(cyclesObserved = 1, stillLearning = true)
        assertFalse(CyclePredictionSummary.showsFertility(learning, cyclesObserved = 1))
        assertTrue(CyclePredictionSummary.range(learning).isNotEmpty())
        val mature = prediction(cyclesObserved = 4, stillLearning = false)
        assertTrue(CyclePredictionSummary.showsFertility(mature, cyclesObserved = 4))
        assertNotNull(CyclePredictionSummary.fertile(mature))
        assertNotNull(CyclePredictionSummary.formatted(mature.predictedOvulation))
    }

    @Test
    fun a11yFollowsTheGate() {
        val suppressed = CycleCalendarGrid.accessibilityLabel(dayNumber = 14, dto = fertileDay, suppressFertility = true)
        assertFalse(localized("cycle.calendar.a11y.ovulation") in suppressed)
        assertFalse(localized("cycle.calendar.a11y.fertile") in suppressed)
        assertTrue(localized("cycle.calendar.a11y.symptoms") in suppressed)
        assertTrue(localized("cycle.calendar.a11y.ovulation") in CycleCalendarGrid.accessibilityLabel(dayNumber = 14, dto = fertileDay, suppressFertility = false))
    }
}

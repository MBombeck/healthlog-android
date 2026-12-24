package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.cycle.CyclePredictionEngine as Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Core/CyclePredictionEngineTests.swift. */
class CyclePredictionEngineTests {
    private val baseProfile = Engine.CycleProfileInput(goal = Engine.CycleTrackingGoal.tryingToConceive)
    private fun cyclesFromGaps(anchor: String, gaps: List<Int>): List<Engine.CycleInput> {
        val starts = gaps.runningFold(anchor) { start, gap -> Engine.addDays(start, gap) }
        return starts.mapIndexed { i, start -> Engine.CycleInput(startDate = start, endDate = starts.getOrNull(i + 1)) }
    }

    @Test
    fun dayMath() {
        assertEquals(1, Engine.dayDiff("2024-01-02", "2024-01-01"))
        assertEquals(-1, Engine.dayDiff("2024-01-01", "2024-01-02"))
        assertEquals(0, Engine.dayDiff("2024-01-01", "2024-01-01"))
        assertEquals(1, Engine.dayDiff("2024-03-11", "2024-03-10"))
        assertEquals(1, Engine.dayDiff("2024-11-04", "2024-11-03"))
        assertEquals("2024-02-01", Engine.addDays("2024-01-31", 1))
        assertEquals("2024-03-11", Engine.addDays("2024-03-10", 1))
        assertEquals("2023-12-31", Engine.addDays("2024-01-01", -1))
    }

    @Test
    fun roundHalfRule() {
        assertEquals(3.0, Engine.roundHalf(2.5), 0.0)
        assertEquals(-3.0, Engine.roundHalf(-2.5), 0.0)
        assertEquals(2.35, Engine.roundHalf(2.345, 2), 0.0)
        assertEquals(-2.35, Engine.roundHalf(-2.345, 2), 0.0)
    }

    @Test
    fun bbtConversion() {
        assertEquals(37.0, Engine.fahrenheitToCelsius2dp(98.6), 0.0)
        assertEquals(36.5, Engine.fahrenheitToCelsius2dp(97.7), 0.0)
    }

    @Test
    fun medianRule() {
        assertEquals(29.0, Engine.median(listOf(28.0, 30.0, 29.0)), 0.0)
        assertEquals(29.0, Engine.median(listOf(28.0, 30.0)), 0.0)
        assertEquals(29.5, Engine.median(listOf(28.0, 31.0)), 0.0)
        assertTrue(Engine.median(emptyList()).isNaN())
    }

    @Test
    fun estimatorRegular() {
        val est = Engine.estimateCycleLength(listOf(28, 28, 28, 28, 28, 28), goal = Engine.CycleTrackingGoal.tryingToConceive, tuning = Engine.Tuning.default)
        assertEquals(28, est.lengthRounded)
        assertEquals(1.0, est.sigma, 0.0)
        assertEquals(6, est.cyclesObserved)
        assertEquals(1.0 / 28.0, est.cv, 1e-9)
    }

    @Test
    fun estimatorIrregular() {
        val est = Engine.estimateCycleLength(listOf(24, 28, 32, 26, 30, 28), goal = Engine.CycleTrackingGoal.tryingToConceive, tuning = Engine.Tuning.default)
        assertEquals(28, est.lengthRounded)
        assertEquals(1.4826 * 2, est.sigma, 1e-9)
    }

    @Test
    fun estimatorOutlierExcluded() {
        val est = Engine.estimateCycleLength(listOf(28, 28, 29, 28, 28, 60), goal = Engine.CycleTrackingGoal.tryingToConceive, tuning = Engine.Tuning.default)
        assertEquals(28, est.lengthRounded)
        assertEquals(5, est.cyclesObserved)
    }

    @Test
    fun estimatorHardBounds() {
        val est = Engine.estimateCycleLength(listOf(28, 28, 14, 28, 29), goal = Engine.CycleTrackingGoal.tryingToConceive, tuning = Engine.Tuning.default)
        assertEquals(4, est.cyclesObserved)
        assertEquals(28, est.lengthRounded)
    }

    @Test
    fun estimatorPerimenopause() {
        val lengths = listOf(28, 30, 26, 40, 24, 32)
        val normal = Engine.estimateCycleLength(lengths, goal = Engine.CycleTrackingGoal.tryingToConceive, tuning = Engine.Tuning.default)
        val peri = Engine.estimateCycleLength(lengths, goal = Engine.CycleTrackingGoal.perimenopause, tuning = Engine.Tuning.default)
        assertTrue(peri.cyclesObserved >= normal.cyclesObserved)
    }

    @Test
    fun periodRun() {
        val logs = listOf(
            Engine.DayLogInput(date = "2024-01-01", flow = Engine.FlowLevel.medium),
            Engine.DayLogInput(date = "2024-01-02", flow = Engine.FlowLevel.heavy),
            Engine.DayLogInput(date = "2024-01-03", flow = Engine.FlowLevel.medium),
            Engine.DayLogInput(date = "2024-01-04", flow = Engine.FlowLevel.light),
            Engine.DayLogInput(date = "2024-01-05", flow = Engine.FlowLevel.spotting)
        )
        assertEquals(5, Engine.observedPeriodLength("2024-01-01", dayLogs = logs, tuning = Engine.Tuning.default))
    }

    @Test
    fun periodLengthMatchesServerBound() {
        val logs = (0 until 14).map { offset ->
            Engine.DayLogInput(date = Engine.addDays("2024-01-01", offset), flow = Engine.FlowLevel.medium)
        }
        val observed = Engine.observedPeriodLength("2024-01-01", dayLogs = logs, tuning = Engine.Tuning.default)
        assertEquals(Engine.Tuning.default.periodMax + 2, observed)
    }

    @Test
    fun adherenceDensityFiniteOnStartDay() {
        val start = "2024-01-01"
        val logs = listOf(
            Engine.DayLogInput(date = start, flow = Engine.FlowLevel.medium)
        )
        val factors = Engine.adherenceFactors(
            lastStart = start,
            estimatedLength = 28.0,
            dayLogs = logs,
            today = start,
            tuning = Engine.Tuning.default
        )
        assertTrue(factors.cAdherence.isFinite())
        assertTrue(factors.logSparsity.isFinite())
        val t = Engine.Tuning.default
        assertEquals(t.adherenceFloor + t.adherenceSlope, factors.cAdherence, 1e-9)
        assertEquals(0.0, factors.logSparsity, 1e-9)
    }

    @Test
    fun adherenceDensityFiniteOnStartDayNoLog() {
        val start = "2024-01-01"
        val factors = Engine.adherenceFactors(
            lastStart = start,
            estimatedLength = 28.0,
            dayLogs = emptyList(),
            today = start,
            tuning = Engine.Tuning.default
        )
        assertTrue(factors.cAdherence.isFinite())
        assertTrue(factors.logSparsity.isFinite())
        val t = Engine.Tuning.default
        assertEquals(t.adherenceFloor, factors.cAdherence, 1e-9)
        assertEquals(t.logSparsityScale, factors.logSparsity, 1e-9)
    }

    @Test
    fun zeroCycles() {
        val cycles = listOf(Engine.CycleInput(startDate = "2026-01-01"))
        val p = Engine.predictCycle(cycles = cycles, profile = baseProfile, today = "2026-01-10")
        assertEquals(Engine.PredictionMethod.calendar, p.method)
        assertEquals(28, p.estimatedCycleLength)
        assertEquals(0, p.cyclesObserved)
        assertTrue(p.stillLearning)
        assertEquals("2026-01-29", p.nextPeriodStart)
        assertEquals("2026-01-25", p.nextPeriodStartLow)
        assertEquals("2026-02-02", p.nextPeriodStartHigh)
        assertEquals(5, p.predictedPeriodLength)
        assertEquals(0.2, p.confidence, 0.0)
    }

    @Test
    fun oneCycle() {
        val cycles = cyclesFromGaps("2026-01-01", listOf(28))
        val p = Engine.predictCycle(cycles = cycles, profile = baseProfile, today = "2026-02-01")
        assertEquals(1, p.cyclesObserved)
        assertTrue(p.stillLearning)
        assertEquals(28, p.estimatedCycleLength)
        assertEquals("2026-02-26", p.nextPeriodStart)
        assertTrue(p.nextPeriodStartHigh > p.nextPeriodStart)
        val hw = Engine.dayDiff(p.nextPeriodStartHigh, p.nextPeriodStart)
        assertTrue(hw >= 4)
    }

    @Test
    fun twoCycles() {
        val cycles = cyclesFromGaps("2026-01-01", listOf(28, 28))
        val p = Engine.predictCycle(cycles = cycles, profile = baseProfile, today = "2026-02-26")
        assertEquals(2, p.cyclesObserved)
        assertTrue(p.stillLearning)
        assertEquals(28, p.estimatedCycleLength)
        assertEquals("2026-03-26", p.nextPeriodStart)
    }

    @Test
    fun regular28Day() {
        val cycles = cyclesFromGaps("2026-01-01", listOf(28, 28, 28))
        val p = Engine.predictCycle(cycles = cycles, profile = baseProfile, today = "2026-03-26")
        assertEquals(28, p.estimatedCycleLength)
        assertEquals(1.0, p.estimatedCycleSd, 0.0)
        assertEquals("2026-04-23", p.nextPeriodStart)
        assertEquals("2026-04-09", p.predictedOvulation)
        assertFalse(p.ovulationConfirmed)
        assertEquals("2026-04-04", p.fertileWindowStart)
        assertEquals("2026-04-10", p.fertileWindowEnd)
        assertEquals(3, p.cyclesObserved)
        assertFalse(p.stillLearning)
        assertEquals(Engine.PredictionMethod.calendar, p.method)
    }

    @Test
    fun orderIndependent() {
        val sorted = cyclesFromGaps("2026-01-01", listOf(28, 28, 28))
        val shuffled = listOf(sorted[2], sorted[0], sorted[3], sorted[1])
        val a = Engine.predictCycle(cycles = sorted, profile = baseProfile, today = "2026-03-26")
        val b = Engine.predictCycle(cycles = shuffled, profile = baseProfile, today = "2026-03-26")
        assertEquals(b, a)
    }

    @Test
    fun irregularWidensBand() {
        val regular = Engine.predictCycle(
            cycles = cyclesFromGaps("2026-01-01", listOf(28, 28, 28, 28)),
            profile = baseProfile, today = "2026-04-23"
        )
        val irregular = Engine.predictCycle(
            cycles = cyclesFromGaps("2026-01-01", listOf(24, 32, 26, 30)),
            profile = baseProfile, today = "2026-04-23"
        )
        val regHW = Engine.dayDiff(regular.nextPeriodStartHigh, regular.nextPeriodStart)
        val irrHW = Engine.dayDiff(irregular.nextPeriodStartHigh, irregular.nextPeriodStart)
        assertTrue(irrHW > regHW)
        assertTrue(irregular.confidence < regular.confidence)
    }

    @Test
    fun lutealOverride() {
        val profile = baseProfile.copy(lutealPhaseLength = 12)
        val p = Engine.predictCycle(
            cycles = cyclesFromGaps("2026-01-01", listOf(28, 28, 28)),
            profile = profile, today = "2026-03-26"
        )
        assertEquals("2026-04-11", p.predictedOvulation)
        assertEquals("2026-04-06", p.fertileWindowStart)
        assertEquals("2026-04-12", p.fertileWindowEnd)
    }

    @Test
    fun lutealClamp() {
        val profile = baseProfile.copy(lutealPhaseLength = 99)
        val p = Engine.predictCycle(
            cycles = cyclesFromGaps("2026-01-01", listOf(28, 28, 28)),
            profile = profile, today = "2026-03-26"
        )
        assertEquals("2026-04-07", p.predictedOvulation)
    }

    @Test
    fun bbtFahrenheitInput() {
        fun log(date: String, fahrenheit: Double, mucus: Engine.CervicalMucus? = null) =
            Engine.DayLogInput(date = date, basalBodyTempC = Engine.fahrenheitToCelsius2dp(fahrenheit), cervicalMucus = mucus)
        val logs = mutableListOf<Engine.DayLogInput>()
        val baseDates = (1..6).map { "2026-04-0$it" }
        for (d in baseDates) {
            logs.add(log(d, fahrenheit = 97.0))
        }
        logs.add(log("2026-04-07", fahrenheit = 97.7, mucus = Engine.CervicalMucus.eggWhite))
        logs.add(log("2026-04-08", fahrenheit = 97.8))
        logs.add(log("2026-04-09", fahrenheit = 97.9))
        val shift = Engine.detectTempShift(logs, thresholdC = 0.2)
        assertEquals("2026-04-06", shift)
        val sympto = Engine.confirmSymptothermal(logs, tuning = Engine.Tuning.default)
        assertEquals("2026-04-06", sympto)
    }

    @Test
    fun phaseBoundaries() {
        val cycle = Engine.PhaseCycle(
            startDate = "2026-01-01",
            nextStart = "2026-01-29",
            ovulationDate = null,
            periodLength = 5,
            lutealLength = 14
        )
        assertEquals(Engine.CyclePhase.menstrual, Engine.phaseForDay("2026-01-01", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.menstrual, Engine.phaseForDay("2026-01-05", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.follicular, Engine.phaseForDay("2026-01-06", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.ovulatory, Engine.phaseForDay("2026-01-14", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.ovulatory, Engine.phaseForDay("2026-01-15", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.ovulatory, Engine.phaseForDay("2026-01-16", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.luteal, Engine.phaseForDay("2026-01-17", cycle = cycle).phase)
        assertEquals(Engine.CyclePhase.luteal, Engine.phaseForDay("2026-01-28", cycle = cycle).phase)
        assertEquals(1, Engine.phaseForDay("2026-01-01", cycle = cycle).dayOfCycle)
        assertEquals(28, Engine.phaseForDay("2026-01-28", cycle = cycle).dayOfCycle)
        assertNull(Engine.phaseForDay("2026-01-29", cycle = cycle).phase)
        assertNull(Engine.phaseForDay("2025-12-31", cycle = cycle).phase)
    }

    @Test
    fun phaseSeriesSpan() {
        val cycle = Engine.PhaseCycle(
            startDate = "2026-01-01", nextStart = "2026-01-29",
            periodLength = 5, lutealLength = 14
        )
        val series = Engine.phaseSeries(from = "2026-01-01", to = "2026-01-05", cycle = cycle)
        assertEquals(5, series.size)
        assertTrue(series.all { it.phase == Engine.CyclePhase.menstrual })
    }
}

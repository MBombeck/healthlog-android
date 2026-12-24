package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.cycle.CyclePredictionEngine.CyclePhase
import dev.healthlog.android.models.cycle.CyclePredictionEngine.DatedPhase
import dev.healthlog.android.models.cycle.CyclePredictionEngine.DayPhase
import dev.healthlog.android.models.cycle.CyclePredictionEngine.PhaseCycle
import dev.healthlog.android.models.cycle.CyclePredictionEngine.Tuning

/** The phase of a day and which day of the cycle it is. Neither for a day outside. */
fun CyclePredictionEngine.phaseForDay(date: String, cycle: PhaseCycle, tuning: Tuning = Tuning.default): DayPhase {
    val offsetFromStart = dayDiff(date, cycle.startDate)
    val cycleLength = dayDiff(cycle.nextStart, cycle.startDate)
    if (offsetFromStart !in 0..<cycleLength) return DayPhase(null, null)
    val dayOfCycle = offsetFromStart + 1
    val periodLength = cycle.periodLength ?: tuning.populationDefaultPeriod
    val lutealLength = clampLuteal(cycle.lutealLength ?: tuning.lutealDefault, tuning)
    val ovulationDate = cycle.ovulationDate ?: addDays(cycle.startDate, cycleLength - lutealLength)
    val menstrualEnd = periodLength - 1
    val ovulationOffset = dayDiff(ovulationDate, cycle.startDate)
    val ovulatoryStart = ovulationOffset - 1
    val ovulatoryEnd = ovulationOffset + 1
    val phase = when {
        offsetFromStart <= menstrualEnd -> CyclePhase.menstrual
        offsetFromStart in ovulatoryStart..ovulatoryEnd -> CyclePhase.ovulatory
        offsetFromStart < ovulatoryStart -> CyclePhase.follicular
        else -> CyclePhase.luteal
    }
    return DayPhase(phase, dayOfCycle)
}

/** Every day from the first to the last, both counted. */
fun CyclePredictionEngine.phaseSeries(from: String, to: String, cycle: PhaseCycle, tuning: Tuning = Tuning.default): List<DatedPhase> =
    (0..dayDiff(to, from)).map { offset ->
        val date = addDays(from, offset)
        val day = phaseForDay(date, cycle, tuning)
        DatedPhase(date, day.phase, day.dayOfCycle)
    }

/** To two decimals before any rule looks at it, as on the server. */
fun CyclePredictionEngine.fahrenheitToCelsius2dp(f: Double): Double = roundHalf((f - 32) / 1.8, 2)

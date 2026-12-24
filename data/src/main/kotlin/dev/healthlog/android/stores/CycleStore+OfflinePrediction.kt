package dev.healthlog.android.stores

import dev.healthlog.android.models.cycle.CycleCalendarWindow
import dev.healthlog.android.models.cycle.CycleForecastPolicy
import dev.healthlog.android.models.cycle.CycleGoalPolicy
import dev.healthlog.android.models.cycle.CyclePredictionEngine
import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import dev.healthlog.android.models.cycle.asPredictionDTO
import dev.healthlog.android.models.cycle.predictCycle
import dev.healthlog.android.util.fromRawValue

/** The forecast of the device from what is known. None where the server withholds one on purpose. */
fun CycleStore.computeOfflinePrediction(today: String = CycleCalendarWindow.todayKey(), replacingServerForecast: Boolean = false) {
    if (CycleForecastPolicy.isWithheld(calendar, profile)) return publishOfflinePrediction(null, dto = null, provenance = null)
    val inputs = cycles.filter { !it.isPredicted }.map {
        CyclePredictionEngine.CycleInput(it.startDate, it.endDate, it.periodEndDate, it.ovulationDate, it.ovulationConfirmed)
    }
    if (inputs.isEmpty()) {
        // Nothing to calculate from. What the server said before stands, unless it just said nothing.
        if (replacingServerForecast) publishOfflinePrediction(null, null, null) else publishOfflinePrediction(null, prediction, predictionProvenance)
        return
    }
    val profileInput = CyclePredictionEngine.CycleProfileInput(
        goal = profile?.goalValue ?: CyclePredictionEngine.CycleTrackingGoal.generalHealth,
        typicalCycleLength = profile?.typicalCycleLength,
        typicalPeriodLength = profile?.typicalPeriodLength,
        lutealPhaseLength = profile?.lutealPhaseLength,
        predictionEnabled = profile?.predictionEnabled ?: true,
        rawChartMode = profile?.rawChartMode ?: false,
    )
    val computed = CyclePredictionEngine.predictCycle(inputs, dayLogs = dayLogsFromCalendar(), profile = profileInput, today = today)
    val dto = computed.asPredictionDTO(goalAllowsFertile = CycleGoalPolicy.allowsFertileWindow(profileInput.goal))
    publishOfflinePrediction(computed, dto, CyclePredictionProvenance.onDevice)
}

private fun CycleStore.dayLogsFromCalendar(): List<CyclePredictionEngine.DayLogInput> = calendar?.days.orEmpty().map { day ->
    CyclePredictionEngine.DayLogInput(
        date = day.date,
        flow = day.flowLevel,
        basalBodyTempC = day.basalBodyTempC,
        ovulationTest = CyclePredictionEngine.OvulationTest.entries.fromRawValue(day.ovulationTest),
        cervicalMucus = CyclePredictionEngine.CervicalMucus.entries.fromRawValue(day.cervicalMucus),
    )
}

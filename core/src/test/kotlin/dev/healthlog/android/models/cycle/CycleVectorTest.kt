package dev.healthlog.android.models.cycle

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.VectorRow
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CervicalMucus
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CycleInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CycleProfileInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CycleTrackingGoal
import dev.healthlog.android.models.cycle.CyclePredictionEngine.DayLogInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.FlowLevel
import dev.healthlog.android.models.cycle.CyclePredictionEngine.NightlyTempInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.OvulationTest
import dev.healthlog.android.models.cycle.CyclePredictionEngine.PhaseCycle
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.json.jsonObject
import org.junit.Test

/** The forecast of the cycle against the answers of the Swift code, see tools/vectors/Sources/vectors/Wellbeing.swift. */
class CycleVectorTest {
    private fun VectorRow.intOrNull(key: String): Int? = numberOrNull(key)?.toInt()

    @Test
    fun predictions() = compare("cycle", "predictions", "name") { row ->
        val profile = VectorRow(checkNotNull(row["profile"]).jsonObject)
        val answer = CyclePredictionEngine.predictCycle(
            cycles = row.rows("cycles").map { CycleInput(startDate = it.text("startDate"), periodEndDate = it.textOrNull("periodEndDate")) },
            dayLogs = row.rows("logs").map {
                DayLogInput(
                    date = it.text("date"),
                    flow = FlowLevel.entries.fromRawValue(it.textOrNull("flow")),
                    basalBodyTempC = it.numberOrNull("temperature"),
                    ovulationTest = OvulationTest.entries.fromRawValue(it.textOrNull("test")),
                    cervicalMucus = CervicalMucus.entries.fromRawValue(it.textOrNull("mucus")),
                )
            },
            profile = CycleProfileInput(
                goal = checkNotNull(CycleTrackingGoal.entries.fromRawValue(profile.text("goal"))),
                typicalCycleLength = profile.intOrNull("cycle"),
                typicalPeriodLength = profile.intOrNull("period"),
                lutealPhaseLength = profile.intOrNull("luteal"),
            ),
            today = row.text("today"),
            nights = row.rows("nights").map { NightlyTempInput(date = it.text("date"), valueC = it.number("value")) },
        )
        mapOf(
            "method" to answer.method.rawValue,
            "next" to answer.nextPeriodStart,
            "low" to answer.nextPeriodStartLow,
            "high" to answer.nextPeriodStartHigh,
            "period" to answer.predictedPeriodLength,
            "fertileStart" to answer.fertileWindowStart,
            "fertileEnd" to answer.fertileWindowEnd,
            "ovulation" to answer.predictedOvulation,
            "confirmed" to answer.ovulationConfirmed,
            "confidence" to answer.confidence,
            "label" to answer.confidenceLabel.rawValue,
            "observed" to answer.cyclesObserved,
            "learning" to answer.stillLearning,
            "length" to answer.estimatedCycleLength,
            "deviation" to answer.estimatedCycleSd,
        )
    }

    @Test
    fun phases() = compare("cycle", "phases") { row ->
        val cycle = PhaseCycle(
            startDate = row.text("start"), nextStart = row.text("next"), ovulationDate = row.textOrNull("ovulation"),
            periodLength = row.intOrNull("period"), lutealLength = row.intOrNull("luteal"),
        )
        val length = CyclePredictionEngine.dayDiff(cycle.nextStart, cycle.startDate)
        val series = CyclePredictionEngine.phaseSeries(
            from = CyclePredictionEngine.addDays(cycle.startDate, -2), to = CyclePredictionEngine.addDays(cycle.startDate, length + 1), cycle = cycle,
        )
        mapOf("days" to series.map { "${it.date} ${it.phase?.rawValue ?: "none"} ${it.dayOfCycle ?: "none"}" })
    }

    @Test
    fun windows() = compare("cycle", "windows") { row ->
        val window = CycleCalendarWindow.covering(monthStart = row.text("first"), monthEnd = row.text("last"), today = row.text("today"))
        mapOf("from" to window.from, "to" to window.to, "anchor" to window.dayAnchor)
    }

    /** Also over the change of the clocks, the 29th of February, and what is no day. */
    @Test
    fun days() = compare("cycle", "days") { row ->
        val a = row.text("a")
        mapOf(
            "days" to CyclePredictionEngine.dayDiff(a, row.text("b")),
            "later" to CyclePredictionEngine.addDays(a, 45),
            "earlier" to CyclePredictionEngine.addDays(a, -400),
        )
    }
}

package dev.healthlog.android.screens.cycle

import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLCycleRing
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.cycle.CyclePhaseSpanDTO
import dev.healthlog.android.models.cycle.CyclePhaseValue
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.models.cycle.CyclePredictionEngine
import dev.healthlog.android.models.cycle.CycleVerdictDTO
import dev.healthlog.android.models.cycle.CycleVerdictState
import dev.healthlog.android.models.cycle.dayDiff
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** From the verdict of the server to what the page shows. It decides nothing itself. */
internal object CycleScreenModel {
    /** Null while the server names no length or no phases. */
    fun ringModel(
        verdict: CycleVerdictDTO,
        prediction: CyclePredictionDTO?,
        centerTitle: String,
        centerSubtitle: String,
        /** While too little is known no fertile day is claimed. */
        suppressFertility: Boolean = false,
    ): HLCycleRing.Model? {
        val length = verdict.cycleLength?.takeIf { it > 0 } ?: return null
        val arcs = segments(verdict.spans, cycleLength = length)
        if (arcs.isEmpty()) return null
        val showsFertility = verdict.stateValue == CycleVerdictState.inCycle && !suppressFertility
        return HLCycleRing.Model(
            cycleLengthDays = length,
            dayOfCycle = verdict.dayOfCycle ?: 1,
            showsDayMarker = verdict.dayOfCycle != null,
            segments = arcs,
            predictedOvulationDay = if (showsFertility) dayIndex(prediction?.predictedOvulation, verdict.cycleStartDate, length) else null,
            fertileWindow = if (showsFertility) dayRange(verdict.fertileWindow.start, verdict.fertileWindow.end, verdict.cycleStartDate, length) else null,
            centerTitle = centerTitle,
            centerSubtitle = centerSubtitle,
        )
    }

    fun phase(verdict: CycleVerdictDTO?): CyclePhasePalette.Phase? = verdict?.phaseValue?.let(::palettephase)

    // MARK: - The words in the middle

    fun centerTitle(verdict: CycleVerdictDTO, hasPrediction: Boolean): String {
        if (verdict.stateValue == CycleVerdictState.overdue) {
            return verdict.overdueDays?.let { localized("cycle.home.center.overdue.title", it) } ?: localized("cycle.home.center.late.title")
        }
        return when (val until = verdict.daysUntilNext) {
            // No forecast, or the day is inside its window.
            null -> localized(if (hasPrediction) "cycle.home.center.dueWindow" else "cycle.home.center.learning.title")
            0 -> localized("cycle.home.center.dueToday")
            else -> localized("cycle.home.center.inDays", until)
        }
    }

    fun centerSubtitle(verdict: CycleVerdictDTO): String {
        if (verdict.stateValue == CycleVerdictState.overdue) {
            // The last start stays known while the next one is late.
            val start = verdict.cycleStartDate?.let { ProfileDay.startOfDay(forKey = it, timeZone = HLClock.zone()) } ?: return localized("cycle.home.center.overdue.subtitle.noStart")
            return localized("cycle.home.center.overdue.subtitle", HLDateFormat.dayMonth(start))
        }
        return verdict.dayOfCycle?.let { localized("cycle.home.center.cycleDay", it) } ?: localized("cycle.home.center.learning.subtitle")
    }

    // MARK: - Arithmetic

    /** Shares of the cycle as whole days. The last one ends with the cycle, whatever was rounded before. */
    fun segments(spans: List<CyclePhaseSpanDTO>, cycleLength: Int): List<HLCycleRing.Model.Segment> {
        val total = spans.sumOf { maxOf(0.0, it.fraction) }
        if (cycleLength <= 0 || total <= 0) return emptyList()
        var cursor = 0
        var accumulated = 0.0
        return spans.mapIndexedNotNull { index, span ->
            accumulated += maxOf(0.0, span.fraction) / total
            val boundary = if (index == spans.lastIndex) cycleLength else minOf(cycleLength, (accumulated * cycleLength).rounded().toInt())
            if (boundary <= cursor) return@mapIndexedNotNull null
            val days = cursor + 1..boundary
            cursor = boundary
            span.phaseValue?.let { HLCycleRing.Model.Segment(palettephase(it), days) }
        }
    }

    /** The day of the cycle a date falls on, from 1. Null outside the cycle that is drawn. */
    fun dayIndex(`for`: String?, cycleStart: String?, cycleLength: Int): Int? {
        if (`for`.isNullOrEmpty() || cycleStart.isNullOrEmpty()) return null
        return (CyclePredictionEngine.dayDiff(`for`, cycleStart) + 1).takeIf { it in 1..maxOf(1, cycleLength) }
    }

    /** Cut to the cycle that is drawn. */
    fun dayRange(from: String?, to: String?, cycleStart: String?, cycleLength: Int): IntRange? {
        if (from.isNullOrEmpty() || to.isNullOrEmpty() || cycleStart.isNullOrEmpty() || cycleLength <= 0) return null
        val low = CyclePredictionEngine.dayDiff(from, cycleStart) + 1
        val high = CyclePredictionEngine.dayDiff(to, cycleStart) + 1
        if (high < 1 || low > cycleLength || low > high) return null
        return maxOf(1, low)..minOf(cycleLength, high)
    }

    fun palettephase(phase: CyclePhaseValue): CyclePhasePalette.Phase = when (phase) {
        CyclePhaseValue.menstrual -> CyclePhasePalette.Phase.menstrual
        CyclePhaseValue.follicular -> CyclePhasePalette.Phase.follicular
        CyclePhaseValue.ovulatory -> CyclePhasePalette.Phase.ovulatory
        CyclePhaseValue.luteal -> CyclePhasePalette.Phase.luteal
    }
}

/** The sections of the page, in the order of every detail page: the figure, what it means, statistics, charts, what lies deeper. */
internal enum class CycleScreenSection {
    ring,
    prediction,
    upcoming,
    statistics,
    temperature,
    history,
    calendar,
    patterns,
    explainer,
    ;

    companion object {
        /** Without a phase there is nothing to explain. */
        fun visible(hasPhase: Boolean): List<CycleScreenSection> = entries.filter { it != explainer || hasPhase }
    }
}

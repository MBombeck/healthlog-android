package dev.healthlog.android.screens.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.designsystem.year
import dev.healthlog.android.models.TimelineDay
import java.util.Locale

/** One name on the axis: the day its step begins, where its line stands, and the text to the right of it. */
data class TimelineAxisLabel(val day: Int, val x: Dp, val text: String)

/**
 * Which names the axis shows, worked out from window, width and the measured
 * width of each text. A name never touches another, "Today" or an edge. On
 * steps of a month or a quarter January is named by its year alone, and years
 * are placed first, so the year always stands. Only the first name may carry
 * its year beside the month, and only where that fits.
 */
object TimelineAxisLabels {
    /** Free room between two names, and between a name and "Today". */
    val gap: Dp = HLSpace.sm

    /** How far to the right of its line a name begins. */
    val lineInset: Dp = HLSpace.xs

    fun text(day: Int, step: TimelineAxisStep, withYear: Boolean, today: Int, locale: Locale = Locale.getDefault()): String {
        val date = TimelineDay.date(day)
        return when (step) {
            TimelineAxisStep.day, TimelineAxisStep.week -> HLDateFormat.dayMonth(date, relativeTo = TimelineDay.date(today), locale = locale)
            TimelineAxisStep.month, TimelineAxisStep.quarter ->
                if (TimelineDay.components(day).month == 1) HLDateFormat.year(date, locale = locale)
                else HLDateFormat.month(date, abbreviated = true, withYear = withYear, locale = locale)
            TimelineAxisStep.year -> HLDateFormat.year(date, locale = locale)
        }
    }

    /** Centred on the line of today, near the end of the plot ending at it. Null when today lies outside the window. */
    fun todaySpan(window: TimelineWindow, today: Int, width: Dp, todayWidth: Dp): ClosedRange<Dp>? {
        if (!window.contains(today)) return null
        val line = width * window.fraction(today + 1.0).toFloat()
        val left = if (line + todayWidth / 2 > width) line - todayWidth else line - todayWidth / 2
        return left..(left + todayWidth)
    }

    /** The names that fit, from left to right. */
    fun labels(
        window: TimelineWindow,
        today: Int,
        width: Dp,
        leadingInset: Dp = 0.dp,
        todayWidth: Dp,
        locale: Locale = Locale.getDefault(),
        measure: (String) -> Dp,
    ): List<TimelineAxisLabel> {
        if (width <= 0.dp) return emptyList()
        val step = TimelineAxisStep.step(window = window, width = width.value.toDouble())
        fun x(day: Int): Dp = width * window.fraction(day.toDouble()).toFloat()
        val starts = step.starts(`in` = window).filter { x(it) >= leadingInset }
        val taken = listOfNotNull(todaySpan(window, today, width, todayWidth)).toMutableList()
        val placed = mutableListOf<TimelineAxisLabel>()
        fun place(day: Int, options: List<String>) {
            val left = x(day) + lineInset
            for (option in options) {
                val span = left..(left + measure(option))
                if (span.endInclusive > width || taken.any { !isApart(span, it, gap) }) continue
                taken += span
                placed += TimelineAxisLabel(day = day, x = x(day), text = option)
                return
            }
        }
        val namesYears = step == TimelineAxisStep.month || step == TimelineAxisStep.quarter
        fun isYear(day: Int): Boolean = namesYears && TimelineDay.components(day).month == 1
        for (day in starts) if (isYear(day)) place(day, listOf(text(day, step, withYear = false, today = today, locale = locale)))
        starts.forEachIndexed { index, day ->
            if (isYear(day)) return@forEachIndexed
            val plain = text(day, step, withYear = false, today = today, locale = locale)
            place(day, if (index == 0 && namesYears) listOf(text(day, step, withYear = true, today = today, locale = locale), plain) else listOf(plain))
        }
        return placed.sortedBy { it.day }
    }

    /** Whether two stretches leave [gap] between them. */
    internal fun isApart(span: ClosedRange<Dp>, other: ClosedRange<Dp>, gap: Dp): Boolean =
        span.start >= other.endInclusive + gap || span.endInclusive + gap <= other.start
}

/** One name on a row of a lane: where it begins, how wide it may be and what it says. */
data class TimelineRowLabel(
    val id: String,
    val x: Dp,
    val width: Dp,
    val text: String,
    /** The name of a mark, above its dot, and not of a bar. */
    val isMark: Boolean,
)

/**
 * Which names a row shows. A name stands whole or not at all. The row's own name
 * goes first and may run on over the pieces after it, whose doses then give way;
 * where even that is too long it shortens to the name alone, and only such a name
 * may stand cut, from [minimumCut] on. A mark near the end of the row ends at its
 * dot, and a row name whose bar begins near the end ends where the row ends.
 */
object TimelineRowLabels {
    data class Candidate(
        val id: String,
        /** Where the text begins behind the start of its bar or its dot. */
        val anchor: Dp,
        val text: String,
        /** Tried when the text does not fit: the name of the medication alone. */
        val short: String? = null,
        /** The name of the row, placed first. */
        val isRowName: Boolean = false,
        val isMark: Boolean = false,
        /** For a mark: where a text in front of the dot ends. */
        val endAnchor: Dp? = null,
    )

    val gap: Dp = HLSpace.xs

    /** The narrowest a cut name stands; below it nothing does. */
    val minimumCut: Dp = 56.dp

    fun place(candidates: List<Candidate>, width: Dp, leadingInset: Dp = 0.dp, measure: (String) -> Dp): List<TimelineRowLabel> {
        val taken = mutableListOf<ClosedRange<Dp>>()
        val placed = mutableListOf<TimelineRowLabel>()
        fun isFree(from: Dp, to: Dp): Boolean =
            from >= leadingInset && to <= width && taken.all { TimelineAxisLabels.isApart(from..to, it, gap) }

        fun take(candidate: Candidate, x: Dp, width: Dp, text: String): Boolean {
            taken += x..(x + width)
            return placed.add(TimelineRowLabel(id = candidate.id, x = x, width = width, text = text, isMark = candidate.isMark))
        }

        for (candidate in candidates.filter { it.isRowName } + candidates.filter { !it.isRowName }.sortedBy { it.anchor }) {
            val start = maxOf(candidate.anchor, leadingInset)
            val end = candidate.endAnchor
            val done = listOfNotNull(candidate.text, candidate.short).any { option ->
                val wide = measure(option)
                when {
                    isFree(start, start + wide) -> take(candidate, start, wide, option)
                    end != null && isFree(end - wide, end) -> take(candidate, end - wide, wide, option)
                    // Moved back, so it ends where the row ends.
                    candidate.isRowName && width - wide < start && isFree(width - wide, width) -> take(candidate, width - wide, wide, option)
                    else -> false
                }
            }
            if (done || !candidate.isRowName) continue
            // Cut, from as far back as the least width needs.
            val cutStart = minOf(start, maxOf(leadingInset, width - minimumCut))
            val limit = taken.map { it.start }.filter { it > cutStart }.minOrNull()?.let { it - gap } ?: width
            val room = minOf(limit, width) - cutStart
            if (room >= minimumCut) take(candidate, cutStart, room, candidate.text)
        }
        return placed.sortedBy { it.x }
    }
}
// omitted: measurer: rememberTextWidth of the design system, which knows the fonts of this app

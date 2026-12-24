package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The measures and dates of the calendar heatmap: weeks as columns, weekdays as rows, today in the last column. */
object HLHeatmapMetrics {
    const val daysPerWeek = 7

    /** The largest a day's dot grows. */
    val maximumSide: Dp = 10.dp

    /** The side of a dot in the legend under the grid. */
    val legendSide: Dp = 8.dp

    /** The fill of a day without anything to show. */
    val emptyFill: Color get() = HLText.primary.opacity(0.08)

    /** The widest a week column grows, so the weeks stay a compact block beside their weekday letters. */
    val maximumColumn: Dp = 28.dp

    /** The most weeks drawn with the regular gap and a letter on every row; a year stands closer and names every other day. */
    const val regularWeeks = 26

    /** Gap between two days, across and down. */
    fun gap(weeks: Int): Dp = if (weeks > regularWeeks) HLSpace.hair else HLSpace.xxs

    /** The width of one week column: an even share, never over [maximumColumn], never under a point. */
    fun column(width: Dp, weeks: Int): Dp {
        if (weeks <= 0 || !width.value.isFinite()) return 1.dp
        val gap = gap(weeks)
        return ((width + gap) / weeks - gap).coerceIn(1.dp, maximumColumn)
    }

    /** The side of a day's dot: the column's width, at most [maximumSide]. */
    fun side(width: Dp, weeks: Int): Dp = minOf(maximumSide, column(width, weeks))

    /** Whether a row carries its weekday letter: every other one in a year, whose rows are too low for a letter each. */
    fun showsLabel(row: Int, weeks: Int): Boolean = weeks <= regularWeeks || row % 2 == 0

    /** How many days before today the cell lies; null for a day still ahead. The days of the week count as in `Calendar`, 1 is Sunday. */
    fun daysBack(row: Int, column: Int, weeks: Int, today: Int, firstWeekday: Int): Int? {
        val days = (weeks - 1 - column) * daysPerWeek + HLWeekStart.rowIndex(of = today, first = firstWeekday) - row
        return days.takeIf { it >= 0 }
    }

    /** The start of the cell's day in [calendar]; null for a day still ahead. */
    fun date(row: Int, column: Int, weeks: Int, now: Instant, calendar: Calendar, firstWeekday: Int): Instant? {
        val back = daysBack(row, column, weeks, calendar.weekday(now), firstWeekday) ?: return null
        return calendar.day(now).minusDays(back.toLong()).atStartOfDay(calendar.timeZone).toInstant()
    }

    /** Weekday letters in `Calendar` order, Sunday first (`veryShortWeekdaySymbols`). */
    internal fun weekdayLetters(locale: Locale): List<String> {
        val sunday = LocalDate.of(2026, 1, 4)
        return (0L until daysPerWeek).map { LocaleFormats.current.date(sunday.plusDays(it).atStartOfDay(ZoneOffset.UTC).toInstant(), "EEEEE", locale, ZoneOffset.UTC) }
    }

    /** Whether the oldest recorded day lies at least [minimumDays] back, so the grid shows a course and not a few stray dots. */
    fun hasEnoughHistory(oldest: Instant?, minimumDays: Int, now: Instant, calendar: Calendar = Calendar.current): Boolean =
        oldest != null && ChronoUnit.DAYS.between(calendar.day(oldest), calendar.day(now)) >= minimumDays
}

/**
 * The one calendar heatmap: one dot per day, weeks as columns, weekdays as rows,
 * today in the last column. Adherence and mood stand on it. The grid owns the
 * measures, the weekday letters and the empty day; a screen gives the day's
 * [mark], which fills the room it is given, and what a tap does.
 *
 * @param firstWeekday the day of the top row, 1 is Sunday
 */
@Composable
fun HLHeatmapGrid(weeks: Int, firstWeekday: Int, modifier: Modifier = Modifier, mark: @Composable (row: Int, column: Int) -> Unit) {
    // The dots do not grow with the text, so at the accessibility sizes the letters go instead of standing in rows too low for them.
    val hasLetters = !LocalDynamicTypeSize.current.isAccessibilitySize
    val locale = LocalConfiguration.current.locales[0]
    val letters = remember(locale, firstWeekday) { HLWeekStart.rotated(HLHeatmapMetrics.weekdayLetters(locale), first = firstWeekday) }
    Layout(
        content = {
            if (hasLetters) {
                letters.forEachIndexed { row, letter ->
                    DynamicTypeSizeLimit(DynamicTypeSize.large) {
                        Text(if (HLHeatmapMetrics.showsLabel(row, weeks)) letter else "", HLTextRole.chartMark, Modifier.clearAndSetSemantics {}, lineLimit = 1)
                    }
                }
            }
            for (index in 0 until HLHeatmapMetrics.daysPerWeek * weeks) Box { mark(index / weeks, index % weeks) }
        },
        // One group, not a scatter of days between the rows of the card.
        modifier = modifier.fillMaxWidth().semantics { isTraversalGroup = true },
    ) { parts, constraints ->
        val first = if (hasLetters) HLHeatmapMetrics.daysPerWeek else 0
        val names = parts.take(first).map { it.measure(Constraints()) }
        val leading = if (hasLetters) names.maxOf { it.width } + HLSpace.xs.roundToPx() else 0
        val room = max(0, constraints.maxWidth - leading).toDp()
        val gap = HLHeatmapMetrics.gap(weeks).toPx()
        val column = HLHeatmapMetrics.column(room, weeks).toPx()
        val side = HLHeatmapMetrics.side(room, weeks).toPx()
        val dot = max(1, floor(side).toInt())
        val marks = parts.drop(first).map { it.measure(Constraints.fixed(dot, dot)) }
        val height = (HLHeatmapMetrics.daysPerWeek * side + (HLHeatmapMetrics.daysPerWeek - 1) * gap).roundToInt()
        layout(constraints.maxWidth, height) {
            names.forEachIndexed { row, name ->
                name.placeRelative(leading - HLSpace.xs.roundToPx() - name.width, (row * (side + gap) + side / 2 - name.height / 2f).roundToInt())
            }
            marks.forEachIndexed { index, day ->
                val x = leading + index % weeks * (column + gap) + column / 2 - min(side, dot.toFloat()) / 2
                day.placeRelative(x.roundToInt(), (index / weeks * (side + gap)).roundToInt())
            }
        }
    }
}

/** A day without anything to show: the quiet dot both heatmaps share. */
@Composable
fun HLHeatmapEmptyMark(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize().background(HLHeatmapMetrics.emptyFill, Circle).strokeBorder(HLText.primary.opacity(0.12), 0.5.dp, Circle))

// inlined: HLHeatmapLayout, letterColumn, sizeThatFits, placeSubviews, weekdayLetters: HLHeatmapGrid

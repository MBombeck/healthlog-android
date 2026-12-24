package dev.healthlog.android.screens.mood

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.DynamicTypeSizeLimit
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.designsystem.swiftUISnappy
import dev.healthlog.android.screens.shared.weekdaySymbols
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observedDisplayFirstWeekday
import dev.healthlog.android.util.rounded
import java.time.Instant
import kotlin.math.ceil

internal object MoodHeatmapSection {
    enum class Mode { twelveWeeks, year }

    private const val weeks = 12
    const val daysPerWeek = 7
    const val yearColumns = 53

    /** Earlier the calendar is almost empty. */
    private const val minHistoryDays = 14

    val cellSize: Dp = 10.dp
    val yearCellSize: Dp = 6.dp

    /** On a wide page the few weeks of a short period do not spread over all of it. */
    val weekColumnMaxWidth: Dp = 28.dp

    /** A year and more are drawn small, everything else in weeks. */
    fun mode(forPeriod: MoodPeriod?): Mode = when (forPeriod) {
        HLTimeRange.year, HLTimeRange.all -> Mode.year
        HLTimeRange.day, HLTimeRange.week, HLTimeRange.month, HLTimeRange.sixMonths, null -> Mode.twelveWeeks
    }

    /** As many columns as the period has weeks, begun ones included. */
    fun compactWeeks(forPeriod: MoodPeriod?): Int =
        if (forPeriod == null || mode(forPeriod) != Mode.twelveWeeks) weeks else ceil(forPeriod.rawValue.toDouble() / daysPerWeek).toInt()

    /** Every second row: the rows of the year are too low for a letter each. */
    fun showsYearLabel(row: Int): Boolean = row % 2 == 0

    /** The day in a cell. Null for the rest of this week. */
    fun day(row: Int, column: Int, columns: Int, firstWeekday: Int, today: Instant, calendar: Calendar): Instant? {
        val todayRow = HLWeekStart.rowIndex(of = calendar.weekday(today), first = firstWeekday)
        val daysBack = (columns - 1 - column) * daysPerWeek + todayRow - row
        return if (daysBack < 0) null else calendar.dateByAddingDays(-daysBack, to = today)
    }

    fun hasEnoughHistory(days: List<Instant>, now: Instant, calendar: Calendar = Calendar.current): Boolean {
        val earliest = days.minOrNull() ?: return false
        return calendar.days(from = calendar.startOfDay(earliest), to = calendar.startOfDay(now)) >= minHistoryDays
    }

    fun meanLabel(dailyAverages: List<MoodDailyAverage>): String? =
        if (dailyAverages.isEmpty()) null else localized("Ø %@", HLValueFormat.number(dailyAverages.map { it.average }.average(), fractionDigits = 1..1))

    fun accessibilityLabel(date: Instant?, bucket: Int?): String = when {
        date == null -> ""
        bucket == null -> localized("%@: no entry", HLDateFormat.dayMonth(date))
        else -> localized("%@: %@", HLDateFormat.dayMonth(date), MoodCopy.levelLabel(bucket))
    }
}

/** From the mean of a day to the depth of its dot. One ink, no colours. */
internal object MoodHeatmapPalette {
    fun bucket(forAvg: Double): Int? = if (forAvg <= 0) null else forAvg.rounded().toInt().coerceIn(1, 5)

    val levelOpacities: List<Double> = listOf(0.5, 0.62, 0.74, 0.87, 1.0)

    /** A day without an entry is no level. */
    const val emptyOpacity = 0.08

    fun opacity(forBucket: Int?): Double = if (forBucket == null || forBucket !in 1..5) emptyOpacity else levelOpacities[forBucket - 1]

    fun fill(forBucket: Int?): Color = HLText.primary.opacity(opacity(forBucket))
}

/**
 * The days as dots, a week in each column. A day with an entry opens it. The
 * grid follows the period of the page; without one it shows twelve weeks.
 */
@Composable
fun MoodHeatmapSection(dailyAverages: List<MoodDailyAverage>, onSelectDay: ((Instant) -> Unit)? = null, period: MoodPeriod? = null) {
    val buckets = remember(dailyAverages) { dailyAverages.mapNotNull { day -> MoodHeatmapPalette.bucket(day.average)?.let { day.day to it } }.toMap() }
    if (buckets.isEmpty() || !MoodHeatmapSection.hasEnoughHistory(dailyAverages.map { it.day }, now = HLClock.now())) return
    var appeared by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val opacity by animateFloatAsState(if (appeared) 1f else 0f, hlAnimation(tween(250, easing = EaseInOut)), label = "appear")
    MoodSectionGap(after = HLSpace.sm) {
        val isStill = LocalAccessibilityReduceMotion.current
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (isStill) 1f else opacity }, Arrangement.spacedBy(HLSpace.sm)) {
            HLSectionHeader(localizedString("Mood calendar"), rank = HLSectionRank.area) {
                MoodHeatmapSection.meanLabel(dailyAverages)?.let {
                    Text(it, font = HLTextRole.rowSubtitle.font.monospacedDigit(), foregroundStyle = HLTextRole.rowSubtitle.color)
                }
            }
            // `.animation(.snappy(duration: 0.25), value: period)` of the page: one grid gives way to the other, and what stands below moves along.
            val fade = hlAnimation(swiftUISnappy<Float>(duration = 0.25))
            val grow = hlAnimation(swiftUISnappy<IntSize>(duration = 0.25))
            AnimatedContent(
                period,
                transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) using SizeTransform(clip = false) { _, _ -> grow } },
                label = "period",
            ) { shown ->
                when (MoodHeatmapSection.mode(shown)) {
                    MoodHeatmapSection.Mode.twelveWeeks -> Grid(
                        columns = MoodHeatmapSection.compactWeeks(shown), cell = MoodHeatmapSection.cellSize, spacing = HLSpace.xxs,
                        columnMaxWidth = MoodHeatmapSection.weekColumnMaxWidth, showsLabel = { true }, buckets, onSelectDay,
                    )
                    // The dots of a year are too small to be touched.
                    MoodHeatmapSection.Mode.year -> Grid(
                        columns = MoodHeatmapSection.yearColumns, cell = MoodHeatmapSection.yearCellSize, spacing = 1.dp,
                        columnMaxWidth = Dp.Infinity, showsLabel = MoodHeatmapSection::showsYearLabel, buckets, onSelectDay = null,
                    )
                }
            }
            Legend()
        }
    }
}

@Composable
private fun Grid(
    columns: Int,
    cell: Dp,
    spacing: Dp,
    columnMaxWidth: Dp,
    showsLabel: (row: Int) -> Boolean,
    buckets: Map<Instant, Int>,
    onSelectDay: ((Instant) -> Unit)?,
) {
    // Monday as always, or what the account chose.
    val firstWeekday = HLWeekStart.observedDisplayFirstWeekday(fallback = 2)
    val calendar = Calendar.current
    val today = calendar.startOfDay(HLClock.now())
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        // At the accessibility sizes the letters do not fit beside the dots; each dot says its day.
        if (!LocalDynamicTypeSize.current.isAccessibilitySize) {
            val labels = HLWeekStart.rotated(weekdaySymbols("EEEEE", LocalConfiguration.current.locales[0]), first = firstWeekday)
            Column(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(spacing), Alignment.End) {
                for (row in labels.indices) WeekdayLabel(if (showsLabel(row)) labels[row] else "", height = cell)
            }
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(spacing)) {
            for (row in 0 until MoodHeatmapSection.daysPerWeek) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(spacing)) {
                    for (column in 0 until columns) {
                        val date = MoodHeatmapSection.day(row, column, columns, firstWeekday, today, calendar)
                        Box(Modifier.weight(1f, fill = false).widthIn(max = columnMaxWidth).fillMaxWidth(), Alignment.Center) {
                            DayDot(date, date?.let(buckets::get), cell, onSelectDay)
                        }
                    }
                }
            }
        }
    }
}

/** Decoration beside the grid: it does not grow with the text, and stands over its row where it is taller. */
@Composable
private fun WeekdayLabel(text: String, height: Dp) = DynamicTypeSizeLimit(DynamicTypeSize.large) {
    Box(Modifier.height(height), Alignment.CenterEnd) {
        Text(text, Modifier.wrapContentHeight(unbounded = true), Font.hlCaption2.weight(Font.Weight.medium), HLText.tertiary)
    }
}

@Composable
private fun DayDot(date: Instant?, bucket: Int?, side: Dp, onSelectDay: ((Instant) -> Unit)?) {
    val spoken = MoodHeatmapSection.accessibilityLabel(date, bucket)
    val dot = Modifier
        .size(side)
        .background(MoodHeatmapPalette.fill(bucket), Circle)
        .then(if (bucket == null) Modifier.strokeBorder(HLText.primary.opacity(0.12), 0.5.dp, Circle) else Modifier)
    if (date != null && bucket != null && onSelectDay != null) {
        val hint = localizedString("Double-tap to open")
        Button(
            { onSelectDay(date) },
            Modifier.semantics {
                contentDescription = spoken
                onClick(hint) { onSelectDay(date); true }
            },
            style = HLPressableButtonStyle.hlRow,
        ) { Spacer(dot) }
    } else {
        Spacer(if (spoken.isEmpty()) dot else dot.semantics { contentDescription = spoken })
    }
}

/** From the worst to the best, in five depths of one ink. */
@Composable
private fun Legend() = Row(Modifier.padding(top = HLSpace.xxs), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
    Text(MoodCopy.scoreLabel(1), font = Font.hlCaption2, foregroundStyle = HLText.secondary)
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) { for (bucket in 1..5) Spacer(Modifier.size(8.dp).background(MoodHeatmapPalette.fill(bucket), Circle)) }
    Text(MoodCopy.scoreLabel(5), font = Font.hlCaption2, foregroundStyle = HLText.secondary)
}

// inlined: twelveWeekGrid, yearGrid, weekdayLabel, yearDay, yearCell, cell, header, legend, bucketByDay, weekdayLabels, calendarWeekdayLabels, effectiveMode, cellSpacing: one grid with other measures
// inlined: size 0.4: the ring of an empty day is 0.5 wide in both grids, a tenth of a point nobody can see
// inlined: HLSpace.xs 2 of 3: one grid draws the weeks and the year

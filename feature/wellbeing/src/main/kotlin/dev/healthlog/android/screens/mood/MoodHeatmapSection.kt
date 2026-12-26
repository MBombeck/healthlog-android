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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.HLChartScaleLegend
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLHeatmapEmptyMark
import dev.healthlog.android.designsystem.HLHeatmapGrid
import dev.healthlog.android.designsystem.HLHeatmapMetrics
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.swiftUISnappy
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

    /** The columns of a year: 52 weeks and the running one. */
    const val yearWeeks = 53

    /** Earlier the calendar is almost empty. */
    const val minHistoryDays = 14

    /** A year and more are drawn small, everything else in weeks. */
    fun mode(forPeriod: MoodPeriod?): Mode = when (forPeriod) {
        HLTimeRange.year, HLTimeRange.all -> Mode.year
        HLTimeRange.day, HLTimeRange.week, HLTimeRange.month, HLTimeRange.sixMonths, null -> Mode.twelveWeeks
    }

    /** As many columns as the period has weeks, begun ones included. */
    fun compactWeeks(forPeriod: MoodPeriod?): Int =
        if (forPeriod == null || mode(forPeriod) != Mode.twelveWeeks) weeks else ceil(forPeriod.rawValue.toDouble() / HLHeatmapMetrics.daysPerWeek).toInt()

    fun hasEnoughHistory(days: List<Instant>, now: Instant): Boolean = HLHeatmapMetrics.hasEnoughHistory(oldest = days.minOrNull(), minimumDays = minHistoryDays, now = now)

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
 * The mood as a calendar of days on [HLHeatmapGrid], the grid of the adherence
 * calendar. A day with an entry opens it. The grid follows the period of the
 * page; without one it shows twelve weeks.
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
            ) { shown -> Grid(shown, buckets, onSelectDay) }
            HLChartScaleLegend(MoodCopy.scoreLabel(1), MoodCopy.scoreLabel(5), (1..5).map(MoodHeatmapPalette::fill), Modifier.padding(top = HLSpace.xxs))
        }
    }
}

@Composable
private fun Grid(period: MoodPeriod?, buckets: Map<Instant, Int>, onSelectDay: ((Instant) -> Unit)?) {
    val isYear = MoodHeatmapSection.mode(period) == MoodHeatmapSection.Mode.year
    val weeks = if (isYear) MoodHeatmapSection.yearWeeks else MoodHeatmapSection.compactWeeks(period)
    // Monday as always, or what the account chose.
    val firstWeekday = HLWeekStart.observedDisplayFirstWeekday(fallback = 2)
    val calendar = Calendar.current
    val now = HLClock.now()
    HLHeatmapGrid(weeks, firstWeekday) { row, column ->
        val date = HLHeatmapMetrics.date(row, column, weeks, now, calendar, firstWeekday)
        // The dots of a year are too small to be touched.
        Cell(date, date?.let(buckets::get), onSelectDay.takeIf { !isYear })
    }
}

@Composable
private fun Cell(date: Instant?, bucket: Int?, onSelectDay: ((Instant) -> Unit)?) {
    val spoken = MoodHeatmapSection.accessibilityLabel(date, bucket)
    when {
        bucket == null -> HLHeatmapEmptyMark(if (spoken.isEmpty()) Modifier else Modifier.semantics { contentDescription = spoken })
        date != null && onSelectDay != null -> {
            val hint = localizedString("Double-tap to open")
            Button(
                { onSelectDay(date) },
                Modifier.fillMaxSize().semantics {
                    contentDescription = spoken
                    onClick(hint) { onSelectDay(date); true }
                },
                style = HLPressableButtonStyle.hlRow,
            ) { Dot(bucket) }
        }
        else -> Dot(bucket, Modifier.semantics { contentDescription = spoken })
    }
}

@Composable
private fun Dot(bucket: Int, modifier: Modifier = Modifier) = Spacer(modifier.fillMaxSize().background(MoodHeatmapPalette.fill(bucket), Circle))

// inlined: cell, header, legend, bucketByDay, effectiveMode: in the section and its grid

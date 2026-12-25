package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.automaticDomain
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SameTimeBaseline
import dev.healthlog.android.models.SameTimeBaselineGate
import dev.healthlog.android.models.SameTimeBaselineMetric
import dev.healthlog.android.models.SameTimeBaselineType
import dev.healthlog.android.models.SameTimeDailyTotal
import dev.healthlog.android.models.of
import dev.healthlog.android.models.sameTimeBaseline
import dev.healthlog.android.models.sameTimeBaselineGate
import dev.healthlog.android.models.sameTimeDailyTotal
import dev.healthlog.android.repositories.series
import dev.healthlog.android.stores.DerivedInsightsStore
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs

/** The running total of today beside what is usual at this time of day. Nothing to compare is no card. */
@Composable
fun SameTimeBaselineBlock(type: SameTimeBaselineType, store: DerivedInsightsStore) {
    val answer = store.sameTimeBaselines[type] ?: return
    val baseline = answer.sameTimeBaseline
    val total = answer.sameTimeDailyTotal
    val learning = SameTimeBaselineBlock.learningProgress(answer.sameTimeBaselineGate)
    when {
        baseline != null -> SameTimeCard(asOfHour = baseline.asOfHour) { Hourly(baseline) }
        // The source reports one total a day, so there is no hour to compare at.
        total != null -> SameTimeCard("insights.sameTimeBaseline.daily.title", asOfHour = null) { DailyTotal(total) }
        learning != null -> SameTimeCard(asOfHour = null) {
            Text(
                localizedString("insights.sameTimeBaseline.gate.learningDay %lld %lld", learning.first, learning.second),
                HLTextRole.rowSubtitle, Modifier.testTag("insights.sameTimeBaseline.gate"),
            )
        }
    }
}

@Composable
private fun SameTimeCard(title: String = "insights.sameTimeBaseline.title", asOfHour: Int?, content: @Composable () -> Unit) = HLCard(
    localizedString(title),
    Modifier.testTag("insights.sameTimeBaseline"),
    trailing = asOfHour?.let { hour -> { Text(localizedString("insights.sameTimeBaseline.asOf %lld", hour), HLTextRole.rowSubtitle, Modifier.testTag("insights.sameTimeBaseline.asOf")) } },
) { Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) { content() } }

private fun figure(label: String, value: Double, unit: String, note: String? = null) =
    HLStatCell(label, value, HLUnit.of(unit), fractionDigits = SameTimeBaselineBlock.fractionDigits(value), note = note)

@Composable
private fun Hourly(baseline: SameTimeBaseline) {
    val number = SameTimeBaselineBlock::formatted
    HLStatGrid(
        listOf(
            figure(localizedString("insights.sameTimeBaseline.today"), baseline.todayValue, baseline.displayUnit),
            figure(
                localizedString("insights.sameTimeBaseline.typical"), baseline.typicalValue, baseline.displayUnit,
                note = localizedString("insights.sameTimeBaseline.range %@ %@", number(baseline.typicalLow), number(baseline.typicalHigh)),
            ),
        ),
        minimumCellWidth = HLLayout.statCellWideMinWidth,
    )
    Text(SameTimeBaselineBlock.bandLine(baseline), HLTextRole.prose, Modifier.testTag("insights.sameTimeBaseline.band"))
    baseline.percentOfTypical?.let {
        Text(localizedString("insights.sameTimeBaseline.percent %@", HLNumberFormat.percent(it)), HLTextRole.rowSubtitle, Modifier.testTag("insights.sameTimeBaseline.percent"))
    }
    Curves(baseline)
}

/** Hour by hour up to now: today, and the usual course dashed. */
@Composable
private fun Curves(baseline: SameTimeBaseline) {
    val points = baseline.curvePoints
    if (points.isEmpty()) return
    var selectedDate: Instant? by remember { mutableStateOf(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, points) { it.scrubDate } }
    val domain = automaticDomain(points.flatMap { listOf(it.today, it.typical) })
    val title = localizedString("insights.sameTimeBaseline.title")
    val summary = SameTimeBaselineBlock.chartSummary(baseline)
    val usual = HLText.secondary.opacity(0.7)
    HLChart(
        dates = SameTimeBaselineBlock.date(forHour = 0)..SameTimeBaselineBlock.date(forHour = maxOf(baseline.asOfHour, 1)),
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
        unit = "",
        modifier = Modifier.clearAndSetSemantics {
            testTag = "insights.sameTimeBaseline.chart"
            contentDescription = title
            stateDescription = summary
        },
        height = HLChartStyle.heightRegular,
        label = SameTimeBaselineBlock::formatted,
        timeZone = ZoneOffset.UTC,
        showsHours = true,
        overlay = { proxy -> DayScrub(proxy, points, selectedDate, selected, baseline.displayUnit, { it.scrubDate }, { selectedDate = it }) { SameTimeBaselineBlock.hourLabel(it.hour) to SameTimeBaselineBlock.formatted(it.today) } },
    ) { proxy ->
        val dash = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray())
        drawPath(monotonePath(points.map { Offset(proxy.x(it.scrubDate), proxy.y(it.typical)) }), usual, style = Stroke(HLChartGrid.thresholdWidth.toPx(), pathEffect = dash))
        drawPath(
            monotonePath(points.map { Offset(proxy.x(it.scrubDate), proxy.y(it.today)) }), HLChartTints.series,
            style = Stroke(HLChartStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.scrubDate, selected.today) }
    }
    Text(localizedString("insights.sameTimeBaseline.legend"), font = Font.hlCaption2, foregroundStyle = HLText.secondary)
}

/** The total of today against the usual full day, and when the source last wrote it. */
@Composable
private fun DailyTotal(total: SameTimeDailyTotal) {
    HLStatGrid(listOf(figure(localizedString("insights.sameTimeBaseline.today"), total.todayValue, total.displayUnit)))
    SameTimeDayTrackScale.placement(today = total.todayValue, low = total.typicalLow, median = total.typicalValue, high = total.typicalHigh)
        ?.let { SameTimeDayTrack(it, total.dayRangeReached) }
    Text(SameTimeBaselineBlock.dailyFraming(total), HLTextRole.prose, Modifier.testTag("insights.sameTimeBaseline.daily.framing"))
    Text(SameTimeBaselineBlock.dailyStamp(total, HLClock.now()), HLTextRole.footnote, Modifier.testTag("insights.sameTimeBaseline.daily.updated"))
}

object SameTimeBaselineBlock {
    fun supportedType(`for`: MetricKind): SameTimeBaselineType? = SameTimeBaselineType.entries.firstOrNull { it.metricKind == `for` }

    /** The days that are there and the days it takes, while it is still learning. Any other gate is no card. */
    fun learningProgress(gate: SameTimeBaselineGate?): Pair<Int, Int>? = when (gate) {
        is SameTimeBaselineGate.LearningUsualDay -> gate.historyDays to SameTimeBaselineMetric.requiredHistoryDays
        is SameTimeBaselineGate.LearningUsualTotal -> gate.historyDays to SameTimeBaselineMetric.requiredTotalDays
        else -> null
    }

    /** The verdict is the server's. */
    fun bandLine(baseline: SameTimeBaseline): String = when (baseline.band) {
        SameTimeBaseline.Band.above -> localized("insights.sameTimeBaseline.band.above %@", formatted(abs(baseline.delta)))
        SameTimeBaseline.Band.below -> localized("insights.sameTimeBaseline.band.below %@", formatted(abs(baseline.delta)))
        SameTimeBaseline.Band.within -> localized("insights.sameTimeBaseline.band.within")
    }

    /** "Usual full day: 6,200 to 9,800 steps". */
    fun dailyFraming(total: SameTimeDailyTotal): String =
        localized("insights.sameTimeBaseline.daily.framing %@ %@ %@", formatted(total.typicalLow), formatted(total.typicalHigh), total.displayUnit)

    /** "Updated today, 14:05 (Garmin)". */
    fun dailyStamp(total: SameTimeDailyTotal, now: Instant, calendar: Calendar = Calendar.current): String {
        val at: Instant = total.updatedAt
        val updated = when {
            calendar.isDate(at, inSameDayAs = now) -> localized("insights.sameTimeBaseline.daily.updatedToday %@", HLTimeFormat.time(at, UserDefaults.standard))
            calendar.isDate(at, inSameDayAs = calendar.dateByAddingDays(-1, to = now)) -> localized("insights.sameTimeBaseline.daily.updatedYesterday")
            else -> localized("insights.sameTimeBaseline.daily.updatedOn %@", HLDateFormat.dayMonth(at, relativeTo = now, calendar = calendar))
        }
        return localized("insights.sameTimeBaseline.daily.stamp %@ %@", updated, SourcePriorityRow.localizedLabel(forSource = total.source))
    }

    fun chartSummary(baseline: SameTimeBaseline): String =
        localized("insights.sameTimeBaseline.a11y %lld %@ %@", baseline.asOfHour, formatted(baseline.todayValue), formatted(baseline.typicalValue))

    /** An hour of the day on the day the chart of the pulse lies on. */
    fun date(forHour: Int): Instant = IntradayPulseChartView.date(forMinute = forHour * 60)

    fun hour(of: Instant): Int = IntradayPulseChartView.minute(of) / 60

    fun hourLabel(hour: Int): String = HLTimeFormat.clock(minutesAfterMidnight = hour * 60, defaults = UserDefaults.standard)

    /** A whole figure without decimals, a half step with one. */
    fun fractionDigits(value: Double): IntRange = if (value == value.rounded()) 0..0 else 1..1

    fun formatted(value: Double): String = HLNumberFormat.decimal(value, fractionDigits = fractionDigits(value).first)
}

val SameTimeBaseline.Point.scrubDate: Instant
    get() = SameTimeBaselineBlock.date(forHour = hour)

/** Today's total grows, so the page asks again whenever it has been away for a while. */
@Composable
internal fun SameTimeBaselineLoad(kind: MetricKind, store: DerivedInsightsStore, freshness: LoadFreshness) {
    val type = SameTimeBaselineBlock.supportedType(kind) ?: return
    HlFreshTask(kind, freshness) { store.loadSameTimeBaseline(type) }
}
// omitted: chartDescriptor, HLChartAX: Android has no audio graph; the chart speaks its summary
// inlined: card, okContent, percentLine, dailyTotalContent, curveChart, learningContent, scrubAnnouncement, number, loadSameTimeBaseline: the composables above
// inlined: HLScrubCallout, hlChartScrub: HLChartFrame with its scrubber
// omitted: t_hour_f006, t_value_8e37: names of the marks in Swift Charts, which nobody reads

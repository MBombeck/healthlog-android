package dev.healthlog.android.screens.labs

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HLZoomTransitionRule
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.automaticDomain
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.hlZoomSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.screens.charts.FullscreenChartFrame
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlin.math.PI
import kotlin.math.sqrt

object BiomarkerChart {
    /** One plotted reading. [printed] is the figure of the report, when the server converted [value]. */
    data class DatedValue(val id: String, val date: Instant, val value: Double, val printed: Double? = null)

    /** The unit, or "Value" where there is none to say. */
    fun valueAxisTitle(unit: String): String = LabUnit.suffix(unit) ?: localized("biomarker.detail.chart.ax.valueAxis")

    /** As the page prints it: every digit it was recorded with, or the decimals of an own metric. */
    fun valueText(point: DatedValue, fractionDigits: IntRange?): String =
        if (fractionDigits != null) HLValueFormat.number(point.value, fractionDigits = fractionDigits) else RecordedNumber.text(point.value, printed = point.printed)

    /** A place on the axis is a computed figure: three significant digits at least. */
    fun spokenValue(value: Double, unit: String): String = LabUnit.appending(unit, to = RecordedNumber.statisticText(value, fractionDigits = 2))

    /** Swift Charts begins at zero, and below it only for a value that is there. The edges of the range are inside too. */
    internal fun valueDomain(values: List<Double>): ClosedFloatingPointRange<Double> {
        val low = values.filter { it.isFinite() }.minOrNull() ?: 0.0
        val upper = automaticDomain(values)
        if (low >= 0) return upper
        return -automaticDomain(values.map { -it }).endInclusive..if (values.any { it > 0 }) upper.endInclusive else 0.0
    }
}

/**
 * Values over time with an optional range, drawn as its two edges and never as
 * a verdict. For a marker of the labs and for a metric of the person's own. A
 * tap opens it on the whole screen, where the phone may turn.
 */
@Composable
fun BiomarkerChart(
    title: String,
    points: List<BiomarkerChart.DatedValue>,
    unit: String,
    referenceLow: Double?,
    referenceHigh: Double?,
    period: HLTimeRange,
    onPeriod: (HLTimeRange) -> Unit,
    isFullscreen: Boolean,
    onFullscreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** The decimals of an own metric. Null for a lab value, which keeps every digit. */
    fractionDigits: IntRange? = null,
    /** One line under the chart. */
    caption: String? = null,
) {
    val series = remember(points) { points.sortedBy { it.date } }
    val hasCourse = series.size >= 2
    val chart = @Composable { height: Dp, open: (() -> Unit)? -> Chart(series, unit, fractionDigits, referenceLow, referenceHigh, height, open) }
    if (hasCourse) {
        val open by rememberUpdatedState { onFullscreen(true) }
        HLCard(modifier = modifier.testTag("chart.card").hlZoomSource(HLZoomTransitionRule.chart).pointerInput(Unit) { detectTapGestures { open() } }) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                chart(HLChartStyle.heightRegular) { open() }
                if (caption != null) Text(caption, HLTextRole.factLabel, Modifier.testTag("chart.card.caption"))
            }
        }
    } else {
        HLCard(modifier = modifier) { HLEmptyNote(localizedString("biomarker.detail.chart.needMore")) }
    }
    Sheet(isFullscreen, { onFullscreen(false) }) {
        FullscreenChartFrame(title, HLTimeRange.entries, period, onPeriod, hasCourse) { BoxWithConstraints(Modifier.fillMaxSize()) { chart(maxHeight, null) } }
    }
}

@Composable
private fun Chart(
    points: List<BiomarkerChart.DatedValue>,
    unit: String,
    fractionDigits: IntRange?,
    referenceLow: Double?,
    referenceHigh: Double?,
    height: Dp,
    open: (() -> Unit)?,
) {
    // The cover stays while another period has no course in it.
    if (points.size < 2) return
    var selectedDate: Instant? by remember { mutableStateOf(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, points) { it.date } }
    val suffix = LabUnit.suffix(unit)
    val domain = BiomarkerChart.valueDomain(points.map { it.value } + listOfNotNull(referenceLow, referenceHigh))
    val references = HLChartReferenceLines.band(referenceLow, referenceHigh, unit = suffix.orEmpty())
    val hint = localizedString("Double-tap to open the chart full screen")
    HLChart(
        dates = points.first().date..points.last().date,
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
        unit = suffix.orEmpty(),
        modifier = Modifier.accessibilityChartDescriptor(descriptor(points, unit)).semantics {
            if (open != null) {
                role = Role.Button
                onClick(hint) { open(); true }
            }
        },
        height = height,
        underlay = { proxy -> with(references) { Labels(proxy) } },
        overlay = { proxy ->
            val announcement = { date: Instant ->
                HLChartScrubber.nearest(date, points) { it.date }?.let { "${HLDateFormat.date(it.date)}, ${LabUnit.appending(unit, to = BiomarkerChart.valueText(it, fractionDigits))}" }
            }
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }, announcement)) {
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(
                            HLDateFormat.date(selected.date), BiomarkerChart.valueText(selected, fractionDigits),
                            Modifier.align(Alignment.TopStart).overSelection(proxy, selected.date), unit = suffix,
                        )
                    }
                }
            }
        },
    ) { proxy ->
        val places = points.map { Offset(proxy.x(it.date), proxy.y(it.value)) }
        drawPath(monotonePath(places), HLChartTints.series, style = Stroke(HLChartStyle.lineWidth.toPx(), join = StrokeJoin.Round))
        val radius = sqrt(HLChartStyle.pointSymbolSize / PI).toFloat().dp.toPx()
        for (place in places) drawCircle(HLChartTints.series, radius, place)
        with(references) { draw(proxy) }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.date, selected.value) }
    }
}

private fun descriptor(points: List<BiomarkerChart.DatedValue>, unit: String) = HLChartAX.singleSeries(
    title = localized("biomarker.detail.chart.a11y"),
    summary = "",
    xAxisTitle = localized("biomarker.detail.chart.ax.dateAxis"),
    yAxisTitle = BiomarkerChart.valueAxisTitle(unit),
    seriesName = localized("biomarker.detail.chart.ax.series"),
    points = points.mapIndexed { index, point -> HLChartAX.Point(index.toDouble(), point.value, HLDateFormat.date(point.date)) },
    yValueLabel = { BiomarkerChart.spokenValue(it, unit) },
)

// omitted: init 1 of 2: from the rows of the labs, with their pages: `BiomarkerSeries` makes the points there
// omitted: biomarker_detail_chart_date, biomarker_detail_chart_value: names of the marks for Audio Graphs of iOS; the chart speaks its own description
// inlined: card, chart, chartDescriptor, hasCourse: the function above, Chart and descriptor

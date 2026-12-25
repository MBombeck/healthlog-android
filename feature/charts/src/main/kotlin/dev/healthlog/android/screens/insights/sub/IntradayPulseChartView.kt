package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.insights.IntradayPulseMath
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The curve of a day over its 24 hours: one line per run without a gap, its
 * span where the server sends one, the resting pulse and the tense part of the day.
 */
@Composable
fun IntradayPulseChartView(
    day: IntradayPulseDTO,
    units: UnitPreferences,
    /** The pulse, or the blood oxygen or the variability of the heart rate. */
    metric: MetricKind = MetricKind.pulse,
    /** What a screen reader calls the curve; null is "Pulse". */
    seriesName: String? = null,
) {
    var selectedDate: Instant? by remember { mutableStateOf(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, day.series) { it.scrubDate } }
    val unit = units.unitLabel(metric)
    val runs = remember(day) { IntradayPulseMath.runs(day.series, day.bucketMinutes) }
    val domain = IntradayPulseChartView.yDomain(day, metric)
    val title = localizedString("insights.intraday.title")
    val summary = IntradayPulseChartView.accessibilitySummary(day)
    val restingLabel = localizedString("insights.intraday.baseline")
    val warn = HLColor.statusWarn
    val quiet = HLText.secondary.opacity(0.7)
    HLChart(
        dates = IntradayPulseChartView.date(forMinute = 0)..IntradayPulseChartView.date(forMinute = 1440),
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
        unit = unit,
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = title
            stateDescription = listOfNotNull(seriesName, summary).joinToString(", ")
        },
        height = HLChartStyle.heightRegular,
        timeZone = ZoneOffset.UTC,
        showsHours = true,
        underlay = { proxy ->
            day.drawableBaseline?.let { baseline ->
                Text(
                    restingLabel,
                    Modifier.layout { measurable, constraints ->
                        val label = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        layout(constraints.maxWidth, label.height) { label.place(0, (proxy.y(baseline) - label.height - HLSpace.xxs.toPx()).roundToInt()) }
                    },
                    font = Font.hlCaption2,
                    foregroundStyle = HLText.secondary,
                )
            }
        },
        overlay = { proxy -> DayScrub(proxy, day.series, selectedDate, selected, unit, { it.scrubDate }, { selectedDate = it }) { HLTimeFormat.clock(minutesAfterMidnight = it.startMinute, defaults = UserDefaults.standard) to HLValueFormat.number(it.mean, fractionDigits = 0..0) } },
    ) { proxy ->
        val dash = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray())
        val width = HLChartGrid.thresholdWidth.toPx()
        day.tension?.let { tension ->
            for (minute in listOf(tension.startMinute, tension.endMinute)) {
                val x = proxy.x(IntradayPulseChartView.date(forMinute = minute))
                drawLine(warn, Offset(x, 0f), Offset(x, size.height), width, pathEffect = dash)
            }
        }
        day.drawableBaseline?.let { drawLine(quiet, Offset(0f, proxy.y(it)), Offset(size.width, proxy.y(it)), width, pathEffect = dash) }
        for (run in runs) {
            if (run.size > 1 && run.all { it.min != null && it.max != null }) {
                val area = monotonePath(run.map { Offset(proxy.x(it.scrubDate), proxy.y(it.max ?: it.mean)) })
                val low = run.map { Offset(proxy.x(it.scrubDate), proxy.y(it.min ?: it.mean)) }
                area.lineTo(low.last().x, low.last().y)
                for (place in low.asReversed()) area.lineTo(place.x, place.y)
                area.close()
                drawPath(area, HLChartTints.seriesLow.opacity(HLChartTints.seriesLow.alpha * 0.25))
            }
            val places = run.map { Offset(proxy.x(it.scrubDate), proxy.y(it.mean)) }
            if (places.size == 1) {
                drawCircle(HLChartTints.series, sqrt(HLChartStyle.pointSymbolSize / PI).toFloat().dp.toPx(), places.single())
            } else {
                drawPath(monotonePath(places), HLChartTints.series, style = Stroke(HLChartStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.scrubDate, selected.mean) }
    }
}

/** The finger over a chart whose points stand on a day: the nearest one, its time and its value. */
@Composable
internal fun <Point> DayScrub(
    proxy: HLChartProxy, points: List<Point>, selectedDate: Instant?, selected: Point?, unit: String,
    date: (Point) -> Instant, onSelect: (Instant?) -> Unit, words: (Point) -> Pair<String, String>,
) {
    val announcement = { at: Instant ->
        HLChartScrubber.nearest(at, points, date)?.let(words)?.let { (time, value) -> HLScrubCallout.spokenText(time, value, unit, marksRecord = false) }
    }
    Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, onSelect, announcement)) {
        if (selected != null) {
            val (time, value) = words(selected)
            with(HLChartScrubber) { HLScrubCallout(time, value, Modifier.align(Alignment.TopStart).overSelection(proxy, date(selected)), unit = unit) }
        }
    }
}

object IntradayPulseChartView {
    /** The fixed day the minutes are laid on. Only offsets from it are ever read. */
    val anchor: Instant = Instant.parse("2001-01-01T00:00:00Z")

    fun date(forMinute: Int): Instant = anchor.addingTimeInterval(forMinute * 60.0)

    fun minute(of: Instant): Int = (of.timeIntervalSince(anchor) / 60).rounded().toInt()

    /** The span of the data with room around it, widened to the resting pulse. */
    fun yDomain(day: IntradayPulseDTO, metric: MetricKind): ClosedFloatingPointRange<Double> {
        val padding = if (metric == MetricKind.spo2) 2.0 else 10.0
        val baseline = listOfNotNull(day.drawableBaseline)
        val low = (day.series.mapNotNull { it.min } + day.series.map { it.mean } + baseline).minOrNull() ?: 40.0
        val high = (day.series.mapNotNull { it.max } + day.series.map { it.mean } + baseline).maxOrNull() ?: 120.0
        val lower = low - padding
        // A saturation never reads above 100 %, so the room stops there.
        val upper = if (metric == MetricKind.spo2) minOf(high + padding, maxOf(high, 100.0)) else high + padding
        return lower..maxOf(upper, lower + 1)
    }

    /** How many readings, over which time of the day, and the resting pulse beside them. */
    fun accessibilitySummary(day: IntradayPulseDTO): String {
        val first = day.series.minOfOrNull { it.startMinute } ?: return localized("insights.intraday.empty")
        val last = day.series.maxOf { it.startMinute }
        val readings = day.series.sumOf { it.count }
        val span = HLNumberFormat.range(IntradayPulseMath.minuteLabel(first), IntradayPulseMath.minuteLabel(last + day.bucketMinutes))
        val baseline = day.drawableBaseline ?: return localized("insights.intraday.a11y %lld %@", readings, span)
        return localized("insights.intraday.a11y.withBaseline %lld %@ %lld", readings, span, baseline.rounded().toInt())
    }
}

/** Where the bucket begins on the axis of the chart. */
val IntradayPulseDTO.Bucket.scrubDate: Instant
    get() = IntradayPulseChartView.date(forMinute = startMinute)
// omitted: chartDescriptor, HLChartAX: Android has no audio graph; the chart speaks its summary
// inlined: envelope, baselineMark, tensionMarks, scrubAnnouncement, yPadding, unitLabel, spokenSeriesName, runs: the composable and yDomain above
// omitted: t_pulse_f7a4, t_minute_4b78, t_low_f793, t_high_c4eb, t_baseline_cc9e: names of the marks in Swift Charts, which nobody reads

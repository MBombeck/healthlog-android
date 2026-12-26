package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.healthlog.android.designsystem.AXChartDescriptor
import dev.healthlog.android.designsystem.AXDataPoint
import dev.healthlog.android.designsystem.AXDataSeriesDescriptor
import dev.healthlog.android.designsystem.AXNumericDataAxisDescriptor
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant

/** The day means as a thin line, what a week makes of them as a strong one, and the mean of all as a line across. */
@Composable
fun MoodTrendChart(series: MoodTrendSeries, modifier: Modifier = Modifier) {
    val daily = series.daily
    if (daily.size < 2) {
        Box(modifier.fillMaxWidth().height(HLChartStyle.height(HLChartRole.side)), Alignment.Center) {
            HLEmptyState("chart.line.uptrend.xyaxis", localizedString("Not enough entries for a trend"))
        }
        return
    }
    var selectedDate by remember { mutableStateOf<Instant?>(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, daily) { it.date } }
    val mean = HLChartReferenceLines(MoodTrendChart.meanLine(series.mean), unit = "")
    HLChart(
        dates = daily.first().date..daily.last().date,
        domain = 0.5..5.5,
        ticks = MoodTrendChart.axisTicks,
        unit = "",
        modifier = modifier.accessibilityChartDescriptor(chartDescriptor(daily)),
        label = MoodTrendChart::axisLabel,
        overlay = { proxy ->
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }) { announcement(it, daily) }) {
                // On its own surface over the curves: it stands where they end.
                with(mean) { Labels(proxy) }
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(
                            title = "${HLDateFormat.weekday(selected.date, abbreviated = true)}, ${HLDateFormat.dayMonth(selected.date)}",
                            value = MoodCopy.scoreLabel(selected.score.rounded().toInt()),
                            modifier = Modifier.align(Alignment.TopStart).overSelection(proxy, selected.date),
                            unit = HLValueFormat.number(selected.score, fractionDigits = 1..1),
                        )
                    }
                }
            }
        },
    ) { proxy ->
        fun line(points: List<MoodTrendSeries.Point>) = monotonePath(points.map { Offset(proxy.x(it.date), proxy.y(it.score)) })
        drawPath(line(daily), HLChartTints.seriesLow, style = Stroke(HLChartStyle.secondaryLineWidth.toPx()))
        drawPath(line(series.movingAverage), HLChartTints.series, style = Stroke(HLChartStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        with(mean) { draw(proxy) }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.date, selected.score) }
    }
}

private fun announcement(date: Instant, daily: List<MoodTrendSeries.Point>): String? =
    HLChartScrubber.nearest(date, daily) { it.date }?.let { localized("%@: %@", HLDateFormat.dayMonth(it.date), MoodCopy.scoreLabel(it.score.rounded().toInt())) }

private fun chartDescriptor(daily: List<MoodTrendSeries.Point>) = AXChartDescriptor(
    title = localized("Mood trend"),
    summary = "",
    xAxis = AXNumericDataAxisDescriptor(localized("Date"), 0.0..maxOf(daily.size - 1, 0).toDouble()) { "" },
    yAxis = AXNumericDataAxisDescriptor(localized("Mood"), 1.0..5.0) { MoodCopy.scoreLabel(it.rounded().toInt()) },
    series = listOf(AXDataSeriesDescriptor(localized("Daily average"), isContinuous = true, daily.mapIndexed { index, point -> AXDataPoint(index.toDouble(), point.score) })),
)

// inlined: makeChartDescriptor, sparseState, daily: chartDescriptor, and the first lines of the chart
// omitted: id: nothing asks for it
// omitted: t_7_day_average_f7da, raw: names of the marks for Audio Graphs of iOS; the chart speaks its own description
// omitted: gridlinePositions: of the audio graph

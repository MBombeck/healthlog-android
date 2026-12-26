package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.AXChartDescriptor
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.automaticDomain
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.cycle.CyclePredictionEngine
import dev.healthlog.android.models.cycle.MenstrualCycleDTO
import dev.healthlog.android.models.cycle.dayDiff
import dev.healthlog.android.screens.shared.symbolRadius
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.util.Locale

internal data class CycleHistoryChartModel(val cycles: List<Cycle>, val averageLength: Int?) {
    data class Cycle(
        val id: String,
        val startDate: String,
        val date: Instant,
        /** The start as the callout names it. */
        val label: String,
        val lengthDays: Int,
        val periodDays: Int,
        val confirmedOvulationDay: Int?,
    )

    companion object {
        private const val shownCycles = 12

        /** The last cycles that have ended. */
        fun build(cycles: List<MenstrualCycleDTO>, averageLength: Int?): CycleHistoryChartModel {
            val closed = cycles.filter { !it.isPredicted && it.lengthDays != null }.sortedByDescending { it.startDate }.take(shownCycles).sortedBy { it.startDate }
            val labels = axisLabels(closed.map { it.startDate })
            return CycleHistoryChartModel(
                closed.zip(labels).mapNotNull { (cycle, label) ->
                    val length = cycle.lengthDays ?: return@mapNotNull null
                    val date = ProfileDay.startOfDay(forKey = cycle.startDate, timeZone = HLClock.zone()) ?: return@mapNotNull null
                    fun day(key: String) = CyclePredictionEngine.dayDiff(key, cycle.startDate) + 1
                    Cycle(
                        cycle.id, cycle.startDate, date, label, length,
                        periodDays = cycle.periodEndDate?.let { maxOf(0, minOf(length, day(it))) } ?: 0,
                        confirmedOvulationDay = cycle.ovulationDate?.takeIf { cycle.ovulationConfirmed }?.let { maxOf(1, minOf(length, day(it))) },
                    )
                },
                averageLength,
            )
        }

        /** Day and month; with the year once two of them would read the same. */
        fun axisLabels(`for`: List<String>, locale: Locale = Locale.getDefault()): List<String> {
            fun labels(withYear: Boolean) = `for`.map { key ->
                // Measured against the day itself the year is left out.
                ProfileDay.startOfDay(forKey = key, timeZone = HLClock.zone())?.let { HLDateFormat.dayMonth(it, relativeTo = if (withYear) Instant.EPOCH else it, locale = locale) } ?: key
            }
            val short = labels(withYear = false)
            return if (short.toSet().size == short.size) short else labels(withYear = true)
        }
    }
}

internal object CycleHistoryChart {
    fun announcement(`for`: Instant, cycles: List<CycleHistoryChartModel.Cycle>): String? =
        HLChartScrubber.nearest(`for`, cycles) { it.date }?.let { "${it.label}, ${localized("cycle.history.days.value", it.lengthDays)}" }
}

/** How long the last cycles were, the period in the darker part, and the average across. */
@Composable
internal fun CycleHistoryChart(cycles: List<MenstrualCycleDTO>, averageLength: Int?) {
    val model = CycleHistoryChartModel.build(cycles, averageLength)
    if (model.cycles.isEmpty()) return
    HLSectionHeader(localizedString("cycle.history.title"), rank = HLSectionRank.area)
    HLCard { LengthChart(model) }
}

/** A column, not a sliver as wide as a day. */
private val barWidth = HLSpace.md

@Composable
private fun LengthChart(model: CycleHistoryChartModel) {
    var selectedDate by remember { mutableStateOf<Instant?>(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, model.cycles) { it.date } }
    val unit = localizedString("cycle.history.axis.days")
    val domain = automaticDomain(model.cycles.map { it.lengthDays.toDouble() } + listOfNotNull(model.averageLength?.toDouble()))
    // The outer bars stand inside the plot, not half over its edge.
    val first = model.cycles.first().date
    val last = model.cycles.last().date
    val room = maxOf(last.timeIntervalSince(first) * 0.045, 86_400.0)
    // The place of the average at the trailing edge.
    val averageRoom = if (model.averageLength == null) 0.dp else scaledMetric(34.dp, relativeTo = Font.TextStyle.caption)
    HLChart(
        // The labels go by the starts alone: a single cycle has none.
        dates = first..last,
        shownDates = first.addingTimeInterval(-room)..last.addingTimeInterval(room),
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
        unit = unit,
        modifier = Modifier.padding(end = averageRoom).accessibilityChartDescriptor(descriptor(model)),
        overlay = { proxy ->
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }) { CycleHistoryChart.announcement(it, model.cycles) }) {
                model.averageLength?.let { average ->
                    Text(
                        "Ø $average", HLTextRole.chartAxis,
                        Modifier.layout { measurable, constraints ->
                            val text = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                text.place(constraints.maxWidth + HLSpace.xs.roundToPx(), (proxy.y(average.toDouble()) - text.height / 2).toDouble().rounded().toInt())
                            }
                        },
                    )
                }
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(selected.label, "${selected.lengthDays}", Modifier.align(Alignment.TopStart).overSelection(proxy, selected.date), unit = unit)
                    }
                }
            }
        },
    ) { proxy ->
        val width = barWidth.toPx()
        for (cycle in model.cycles) {
            val x = proxy.x(cycle.date)
            val period = proxy.y(cycle.periodDays.toDouble())
            val top = proxy.y(cycle.lengthDays.toDouble())
            drawRect(HLChartTints.series, Offset(x - width / 2, period), Size(width, size.height - period))
            drawRect(HLChartTints.seriesLow, Offset(x - width / 2, top), Size(width, period - top))
            cycle.confirmedOvulationDay?.let { day ->
                val radius = symbolRadius(HLChartStyle.latestPointSymbolSize) * 1.1f
                val y = proxy.y(day.toDouble())
                drawPath(
                    Path().apply {
                        moveTo(x, y - radius)
                        lineTo(x + radius, y)
                        lineTo(x, y + radius)
                        lineTo(x - radius, y)
                        close()
                    },
                    HLText.primary,
                )
            }
        }
        model.averageLength?.let {
            val y = proxy.y(it.toDouble())
            drawLine(
                HLText.secondary, Offset(0f, y), Offset(size.width, y), HLChartGrid.thresholdWidth.toPx(),
                pathEffect = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { dash -> dash.toPx() }.toFloatArray()),
            )
        }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.date, selected.lengthDays.toDouble()) }
    }
}

private fun descriptor(model: CycleHistoryChartModel): AXChartDescriptor = HLChartAX.singleSeries(
    title = localized("cycle.history.title"),
    summary = localized("cycle.history.accessibility.summary"),
    xAxisTitle = localized("cycle.history.axis.cycle"),
    yAxisTitle = localized("cycle.history.axis.days"),
    seriesName = localized("cycle.history.series"),
    points = model.cycles.mapIndexed { index, cycle -> HLChartAX.Point(index.toDouble(), cycle.lengthDays.toDouble(), cycle.label) },
    yValueLabel = { localized("cycle.history.days.value", it.toInt()) },
)

// omitted: startLabel: only a test reads it on iOS
// omitted: cycle_history_period, cycle_history_ovulation_confirmed, cycle_history_average: names of the marks for Audio Graphs of iOS; the chart speaks its own description
// inlined: chart, length: in the chart

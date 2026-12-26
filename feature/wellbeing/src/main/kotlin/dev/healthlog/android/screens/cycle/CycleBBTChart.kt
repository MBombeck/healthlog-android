package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import dev.healthlog.android.designsystem.AXChartDescriptor
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLAppearance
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
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.cycle.CalendarDayDTO
import dev.healthlog.android.models.cycle.CyclePhaseValue
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.models.cycle.CyclePredictionEngine
import dev.healthlog.android.models.cycle.MenstrualCycleDTO
import dev.healthlog.android.models.cycle.addDays
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.transform
import dev.healthlog.android.screens.shared.symbolRadius
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.floor

internal data class CycleBBTChartModel(val points: List<Point>, val lineSegments: List<LineSegment>, val ovulation: Ovulation?) {
    data class Point(val day: String, val date: Instant, val value: Double, val phase: CyclePhaseValue?, val excluded: Boolean)

    /** What is drawn without a break. */
    data class LineSegment(val id: Int, val points: List<Point>)

    data class Ovulation(val day: String, val date: Instant, val confirmed: Boolean)

    val hasEnoughData: Boolean get() = points.size >= 2

    /** Close to the readings: they differ by tenths, and from zero nobody would see it. */
    val yDomain: ClosedFloatingPointRange<Double>
        get() {
            val low = points.minOfOrNull { it.value } ?: return 0.0..1.0
            val high = points.maxOf { it.value }
            val room = maxOf((high - low) * 0.25, 0.2)
            return floor((low - room) * 10) / 10..ceil((high + room) * 10) / 10
        }

    /** The same chart in the unit of the account. */
    fun converted(display: (Double) -> Double): CycleBBTChartModel {
        fun map(point: Point) = point.copy(value = display(point.value))
        return copy(points = points.map(::map), lineSegments = lineSegments.map { segment -> segment.copy(points = segment.points.map(::map)) })
    }

    companion object {
        /** The readings of the running cycle, or of the last five weeks before there is one. */
        fun build(days: List<CalendarDayDTO>, cycles: List<MenstrualCycleDTO>, prediction: CyclePredictionDTO?, today: String): CycleBBTChartModel {
            val observed = cycles.filter { cycle -> !cycle.isPredicted && cycle.startDate <= today && cycle.endDate.let { it == null || it >= today } }.maxByOrNull { it.startDate }
            val from = observed?.startDate ?: CyclePredictionEngine.addDays(today, -34)
            val points = days.filter { it.date in from..today }.sortedBy { it.date }.mapNotNull { day ->
                val value = day.basalBodyTempC ?: return@mapNotNull null
                val date = chartDate(day.date) ?: return@mapNotNull null
                Point(day.date, date, value, day.phaseValue, day.temperatureExcluded)
            }
            fun ovulation(day: String?, confirmed: Boolean): Ovulation? =
                if (day == null || day !in from..today) null else chartDate(day)?.let { Ovulation(day, it, confirmed) }
            return CycleBBTChartModel(
                points,
                segments(points),
                ovulation(observed?.ovulationDate, confirmed = observed?.ovulationConfirmed == true)
                    ?: ovulation(prediction?.predictedOvulation, confirmed = prediction?.ovulationConfirmed == true),
            )
        }

        /** A reading that is left out breaks the line. */
        private fun segments(points: List<Point>): List<LineSegment> {
            val runs = mutableListOf<MutableList<Point>>()
            var isOpen = false
            for (point in points) {
                if (!point.excluded) {
                    if (isOpen) runs.last() += point else runs += mutableListOf(point)
                }
                isOpen = !point.excluded
            }
            return runs.mapIndexed { index, run -> LineSegment(index, run) }
        }

        fun chartDate(key: String, timeZone: ZoneId = HLClock.zone()): Instant? = ProfileDay.startOfDay(forKey = key, timeZone = timeZone)
    }
}

internal object CycleBBTChart {
    fun unitText(units: UnitPreferences): String = units.transform(MetricKind.bodyTemperature).suffix ?: localized("cycle.bbt.axis.celsius")

    /** Two decimals, as it was entered. */
    fun valueText(value: Double): String = HLValueFormat.number(value, fractionDigits = 2..2)

    fun announcement(`for`: Instant, points: List<CycleBBTChartModel.Point>, units: UnitPreferences): String? =
        HLChartScrubber.nearest(`for`, points) { it.date }?.let { "${HLDateFormat.dayMonth(it.date)}, ${valueText(it.value)} ${unitText(units)}" }
}

/** The basal temperature of this cycle, each reading in the colour of its phase, and the day of the ovulation. */
@Composable
internal fun CycleBBTChart(days: List<CalendarDayDTO>, cycles: List<MenstrualCycleDTO>, prediction: CyclePredictionDTO?, rawMode: Boolean, today: String, units: UnitPreferences) {
    val model = CycleBBTChartModel.build(days, cycles, prediction, today).converted { units.displayValue(it, MetricKind.bodyTemperature) }
    // One reading is no curve, and a card that says so would only take room.
    if (!model.hasEnoughData) return
    HLSectionHeader(localizedString("cycle.bbt.title"), rank = HLSectionRank.area)
    HLCard { TemperatureChart(model, rawMode, units) }
}

@Composable
private fun TemperatureChart(model: CycleBBTChartModel, rawMode: Boolean, units: UnitPreferences) {
    var selectedDate by remember { mutableStateOf<Instant?>(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, model.points) { it.date } }
    val unit = CycleBBTChart.unitText(units)
    val scheme = HLAppearance.colorScheme
    val ovulation = model.ovulation.takeIf { !rawMode }
    HLChart(
        dates = model.points.first().date..model.points.last().date,
        domain = model.yDomain,
        ticks = chartTicks(model.yDomain, null, LocalDynamicTypeSize.current),
        unit = unit,
        modifier = Modifier.accessibilityChartDescriptor(descriptor(model, units)),
        underlay = { proxy ->
            if (ovulation != null) {
                Text(
                    localizedString(if (ovulation.confirmed) "cycle.bbt.ovulation.confirmed" else "cycle.bbt.ovulation.estimated"), HLTextRole.chartMark,
                    Modifier.layout { measurable, constraints ->
                        val text = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val left = proxy.x(ovulation.date).toDouble().rounded().toInt().coerceIn(0, maxOf(0, constraints.maxWidth - text.width))
                        // Over the line, in the room above the plot.
                        layout(constraints.maxWidth, text.height) { text.place(left, -text.height - HLSpace.xxs.roundToPx()) }
                    },
                )
            }
        },
        overlay = { proxy ->
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }) { CycleBBTChart.announcement(it, model.points, units) }) {
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(
                            HLDateFormat.dayMonth(selected.date), CycleBBTChart.valueText(selected.value),
                            Modifier.align(Alignment.TopStart).overSelection(proxy, selected.date), unit = unit,
                        )
                    }
                }
            }
        },
    ) { proxy ->
        fun place(point: CycleBBTChartModel.Point) = Offset(proxy.x(point.date), proxy.y(point.value))
        for (segment in model.lineSegments) {
            val line = Path().apply { segment.points.map(::place).forEachIndexed { index, place -> if (index == 0) moveTo(place.x, place.y) else lineTo(place.x, place.y) } }
            drawPath(line, HLChartTints.series, style = Stroke(HLChartStyle.lineWidth.toPx()))
        }
        for (point in model.points) {
            val phase = point.phase
            if (point.excluded) {
                drawCross(HLText.tertiary, place(point), symbolRadius(HLChartStyle.latestPointSymbolSize))
            } else {
                val tint = if (rawMode || phase == null) HLChartTints.seriesMid else CyclePhasePalette.tint(CycleScreenModel.palettephase(phase), scheme)
                drawCircle(tint, symbolRadius(HLChartStyle.scatterSymbolSize), place(point))
            }
        }
        if (ovulation != null) {
            val x = proxy.x(ovulation.date)
            val dash = if (ovulation.confirmed) null else PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray())
            drawLine(HLText.secondary, Offset(x, 0f), Offset(x, size.height), HLChartGrid.thresholdWidth.toPx(), pathEffect = dash)
        }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.date, selected.value) }
    }
}

/** A reading that is left out of the curve. */
private fun DrawScope.drawCross(color: Color, at: Offset, radius: Float) {
    val arm = radius * 0.8f
    val width = radius * 0.6f
    drawLine(color, at + Offset(-arm, -arm), at + Offset(arm, arm), width)
    drawLine(color, at + Offset(-arm, arm), at + Offset(arm, -arm), width)
}

private fun descriptor(model: CycleBBTChartModel, units: UnitPreferences): AXChartDescriptor = HLChartAX.singleSeries(
    title = localized("cycle.bbt.title"),
    summary = localized("cycle.bbt.accessibility.summary"),
    xAxisTitle = localized("cycle.bbt.axis.date"),
    yAxisTitle = localized("cycle.bbt.axis.temperature"),
    seriesName = localized("cycle.bbt.series"),
    points = model.points.mapIndexed { index, point -> HLChartAX.Point(index.toDouble(), point.value, HLDateFormat.dayMonth(point.date, relativeTo = point.date)) },
    yValueLabel = { value -> units.transform(MetricKind.bodyTemperature).suffix?.let { "${CycleBBTChart.valueText(value)} $it" } ?: localized("cycle.bbt.value", value) },
)

// inlined: chart, pointColor, palettePhase: in the chart
// omitted: segment, cycle_bbt_ovulation: names of the marks for Audio Graphs of iOS; the chart speaks its own description

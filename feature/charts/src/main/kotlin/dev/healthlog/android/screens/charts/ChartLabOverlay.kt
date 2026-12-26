package dev.healthlog.android.screens.charts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.TimelineLabBand
import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.TimelineLabReport
import dev.healthlog.android.models.TimelineLabSeries
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.screens.labs.LabRangeBadge
import dev.healthlog.android.screens.labs.localizedLabel
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max

object ChartLabOverlay {
    /** A chart beside the main one. */
    val chartHeight: Dp get() = HLChartStyle.height(HLChartRole.side)

    /** One point as drawn: the reading, and where on the axis of the days it stands. */
    data class Plotted(val point: TimelineLabPoint, val date: Instant) {
        val id: String get() = point.id
    }

    /**
     * Oldest first. Readings of one day stay apart: three hours between two,
     * centred on noon. A point whose day cannot be read is left out, not guessed.
     */
    fun plotted(points: List<TimelineLabPoint>, calendar: Calendar = Calendar.current): List<Plotted> =
        points.groupBy { it.date }.flatMap { (day, sameDay) ->
            val noon = TimelineRepository.date(fromDayKey = day, calendar = calendar) ?: return@flatMap emptyList()
            val centre = (sameDay.size - 1) / 2.0
            sameDay.mapIndexed { index, point -> Plotted(point, noon.plusSeconds(((index - centre) * 3 * 3600).toLong())) }
        }.sortedBy { it.date }

    fun nearest(to: Instant, `in`: List<Plotted>): Plotted? = `in`.minByOrNull { abs(it.date.timeIntervalSince(to)) }

    /** Every reading and both edges of the range, with a little room. */
    fun valueDomain(points: List<TimelineLabPoint>, band: TimelineLabBand?): ClosedFloatingPointRange<Double> {
        val values = (points.map { it.value } + listOfNotNull(band?.low, band?.high)).filter { it.isFinite() }
        val low = values.minOrNull() ?: return 0.0..1.0
        val high = values.max()
        val span = high - low
        val pad = if (span > 0) span * 0.15 else max(abs(high) * 0.1, 1.0)
        return (low - pad)..(high + pad)
    }

    fun symbolName(status: LabRangeStatus): String = when (status) {
        LabRangeStatus.above -> "arrowtriangle.up.fill"
        LabRangeStatus.below -> "arrowtriangle.down.fill"
        LabRangeStatus.inRange, LabRangeStatus.unknown -> "circle.fill"
    }

    fun dayText(dayKey: String): String =
        TimelineRepository.date(fromDayKey = dayKey)?.let { HLDateFormat.date(it, style = HLDateFormat.Style.long) } ?: dayKey

    /** As the page of the labs prints it: a converted value keeps as many digits as the figure of the report had. */
    fun valueText(point: TimelineLabPoint, unit: String): String = LabUnit.appending(unit, to = RecordedNumber.text(point.value, printed = point.sourceValue))

    /** "6,1 %, Über Bereich" */
    fun spokenValue(point: TimelineLabPoint, unit: String): String = "${valueText(point, unit)}, ${point.rangeStatus.localizedLabel}"

    fun excludedLine(count: Int): String =
        if (count == 1) localized("insights.labOverlay.excluded.one") else localized("insights.labOverlay.excluded %lld", count)

    fun emptyLine(name: String): String = localized("insights.labOverlay.empty %@", name)
}

/**
 * One lab value over the window of the chart, on an axis of its own right under
 * it. Every point is one reading as the server sent it. The range is two dashed
 * edges; a reading above or below it is a triangle, the others are dots. The
 * verdict is the server's and never an alarm. A tap shows a reading with its
 * day, its range and its report; until then the newest one stands there.
 */
@Composable
fun ChartLabOverlay(
    series: TimelineLabSeries,
    /** The first and the last day of the chart. */
    window: ClosedRange<Instant>,
    /** A newer window is on its way: it dims like the chart above. */
    isRefreshing: Boolean = false,
    /** The page of the report. Null as long as there is none to open. */
    openRecord: (RelatedLink) -> (() -> Unit)? = { null },
) {
    var pinnedID: String? by remember(series.key) { mutableStateOf(null) }
    val plotted = remember(series.points) { ChartLabOverlay.plotted(series.points) }
    val shown = plotted.firstOrNull { it.id == pinnedID } ?: plotted.lastOrNull()
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(HLSpace.xs)) {
                Text(series.name, HLTextRole.rowTitle, Modifier.weight(1f, fill = false).alignByBaseline())
                LabUnit.suffix(series.unit)?.let { Text(it, HLTextRole.rowSubtitle, Modifier.alignByBaseline()) }
            }
            if (shown == null) {
                HLEmptyNote(ChartLabOverlay.emptyLine(series.name), Modifier.testTag("insights.labOverlay.empty"))
            } else {
                LabChart(series, plotted, shown, window, Modifier.alpha(if (isRefreshing) 0.45f else 1f)) { pinnedID = it }
                ChartLabPointDetail(shown.point, series, openRecord)
            }
            if (series.excluded > 0) Text(ChartLabOverlay.excludedLine(series.excluded), HLTextRole.rowSubtitle, Modifier.testTag("insights.labOverlay.excluded"))
        }
    }
}

@Composable
private fun LabChart(
    series: TimelineLabSeries, plotted: List<ChartLabOverlay.Plotted>, shown: ChartLabOverlay.Plotted, window: ClosedRange<Instant>, modifier: Modifier, pin: (String) -> Unit,
) {
    var selectedDate: Instant? by remember { mutableStateOf(null) }
    val pinNearest = { date: Instant -> ChartLabOverlay.nearest(date, plotted)?.let { pin(it.id) } ?: Unit }
    val domain = ChartLabOverlay.valueDomain(series.points, series.band)
    val references = HLChartReferenceLines.band(series.band?.low, series.band?.high, unit = series.unit)
    HLChart(
        dates = window,
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current, desiredCount = 3),
        // It stands in the head of the card.
        unit = "",
        modifier = modifier.testTag("insights.labOverlay.chart"),
        height = ChartLabOverlay.chartHeight,
        // The edges of the range lie over the points, as their label does.
        underlay = { proxy ->
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val x = proxy.x(shown.date)
                    drawLine(
                        HLChartTints.seriesLow, Offset(x, 0f), Offset(x, size.height), HLChartGrid.thresholdWidth.toPx(),
                        pathEffect = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray()),
                    )
                },
            )
            for (entry in plotted) {
                val day = ChartLabOverlay.dayText(entry.point.date)
                val value = ChartLabOverlay.spokenValue(entry.point, series.unit)
                Image(
                    ChartLabOverlay.symbolName(entry.point.rangeStatus),
                    Modifier
                        .layout { measurable, constraints ->
                            val symbol = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                            layout(symbol.width, symbol.height) {
                                symbol.place((proxy.x(entry.date) - symbol.width / 2f).toDouble().rounded().toInt(), (proxy.y(entry.point.value) - symbol.height / 2f).toDouble().rounded().toInt())
                            }
                        }
                        .clearAndSetSemantics {
                            contentDescription = day
                            stateDescription = value
                        },
                    Font.hlIcon(if (entry.id == shown.id) HLIconSize.sm else HLIconSize.xs),
                    HLChartTints.series,
                )
            }
            with(references) { Labels(proxy) }
        },
        overlay = { proxy ->
            val announcement = { date: Instant ->
                ChartLabOverlay.nearest(date, plotted)?.let { "${ChartLabOverlay.dayText(it.point.date)}, ${ChartLabOverlay.spokenValue(it.point, series.unit)}" }
            }
            val select = { date: Instant? ->
                selectedDate = date
                date?.let(pinNearest) ?: Unit
            }
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, select, announcement, onPick = pinNearest))
        },
    ) { proxy -> with(references) { draw(proxy) } }
}

object ChartLabPointDetail {
    fun reportTitle(report: TimelineLabReport): String = report.title.orEmpty().trim().ifEmpty { localized("insights.labOverlay.report.untitled") }

    internal fun rangeText(low: Double?, high: Double?, unit: String): String? {
        val text = when {
            low != null && high != null -> localized("labs.detail.range.both", RecordedNumber.limitText(low), RecordedNumber.limitText(high))
            low != null -> localized("labs.detail.range.min", RecordedNumber.limitText(low))
            high != null -> localized("labs.detail.range.max", RecordedNumber.limitText(high))
            else -> return null
        }
        return LabUnit.appending(unit, to = text)
    }
}

/** The reading under the chart: its value with the verdict, its day, its range, and the report it was read from. */
@Composable
fun ChartLabPointDetail(point: TimelineLabPoint, series: TimelineLabSeries, openRecord: (RelatedLink) -> (() -> Unit)?) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Text(ChartLabOverlay.valueText(point, series.unit), Modifier.weight(1f, fill = false).alignByBaseline(), HLTextRole.objectName.font.monospacedDigit(), HLTextRole.objectName.color)
            LabRangeBadge(point.rangeStatus, Modifier.alignByBaseline())
        }
        Text(ChartLabOverlay.dayText(point.date), HLTextRole.rowSubtitle)
        ChartLabPointDetail.rangeText(point.referenceLow, point.referenceHigh, series.unit)?.let { Text(it, HLTextRole.rowSubtitle) }
        val report = point.report ?: return@Column
        val title = ChartLabPointDetail.reportTitle(report)
        val open = openRecord(RelatedLink(RelatedLink.Kind.document, recordID = report.id, label = title, date = point.date)) ?: return@Column
        val spoken = localizedString("insights.labOverlay.report.a11y %@", title)
        HLRowButton(open, Modifier.testTag("insights.labOverlay.report").semantics { contentDescription = spoken }) {
            Row(Modifier.heightIn(min = HLLinkButton.hitHeight).clearAndSetSemantics {}, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                Image("doc.text", font = Font.hlFootnote.weight(Font.Weight.semibold), foregroundStyle = HLText.secondary)
                Text(title, Modifier.weight(1f, fill = false), Font.hlSubhead.weight(Font.Weight.semibold), HLText.secondary, lineLimit = 2)
            }
        }
    }

// inlined: header, chart, shownPoint: ChartLabOverlay and LabChart
// inlined: LabResultDetailScreen: rangeText of ChartLabPointDetail, the page of a reading is not here yet
// inlined: RelatedRecordDestination: openRecord
// omitted: chart_laboverlay_day, chart_laboverlay_value: names of the marks for Audio Graphs of iOS

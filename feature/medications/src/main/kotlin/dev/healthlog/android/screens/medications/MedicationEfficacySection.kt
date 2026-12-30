package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartLegend
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLMenuLabel
import dev.healthlog.android.designsystem.HLReferenceLineStyle
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSparkline
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Menu
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.models.EfficacyTargetSelection
import dev.healthlog.android.models.MedicationEfficacyDTO
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.autocorrelationCaveatText
import dev.healthlog.android.models.symbolName
import dev.healthlog.android.repositories.series
import dev.healthlog.android.stores.adherence
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What happened to the figures a medication is held against, around its start.
 * Every number is the server's; nothing here says that the medication did it.
 */
@Composable
fun MedicationEfficacySection(efficacy: MedicationEfficacyDTO, onSelectTarget: (EfficacyTargetSelection) -> Unit) {
    HLSectionHeader(localizedString("med.wirkung.title"), rank = HLSectionRank.area)
    if (!efficacy.overrideOptions.isEmpty) RetargetControl(efficacy.overrideOptions, efficacy.resolution.isOverride, onSelectTarget)
    for (target in efficacy.targets) key(target.id) { TargetCard(target, efficacy) }
}

@Composable
private fun TargetCard(target: MedicationEfficacyDTO.Target, efficacy: MedicationEfficacyDTO) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            Text(target.label, Modifier.weight(1f), HLRowTitle.font, HLText.primary)
            if (target.primary) HLBadge(localizedString("med.wirkung.primaryBadge"))
        }
        if (target.series.size >= 2) {
            TargetChart(target, efficacy.markers)
        } else {
            Text(localizedString("med.wirkung.noSeries"), HLTextRole.factLabel, Modifier.fillMaxWidth().padding(vertical = HLSpace.sm))
        }
        BeforeAfterCard(target, efficacy.minWeeksPerSide)
        if (efficacy.adherence.isNotEmpty()) AdherenceReadout(efficacy.adherence)
        MedicationEfficacySection.footNote(target, efficacy.markers)?.let { Text(it, HLTextRole.footnote) }
    }
}

object MedicationEfficacySection {
    fun footNote(target: MedicationEfficacyDTO.Target, markers: MedicationEfficacyDTO.Markers): String? = listOfNotNull(
        target.levelShift?.takeIf { it.isNearStart }?.at?.let { localized("med.wirkung.levelShift", HLDateFormat.date(it)) },
        if (markers.startFromFirstReading) localized("med.wirkung.startFallback") else null,
        target.autocorrelationCaveatText,
    ).ifEmpty { null }?.joinToString(" ")

    /** The values and the usual range with a quarter of their spread around them; never below zero for values that are not. */
    fun domain(values: List<Double>): ClosedFloatingPointRange<Double> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) return 0.0..1.0
        val low = finite.min()
        val high = finite.max()
        val pad = maxOf((high - low) * 0.25, maxOf(abs(low), abs(high)) * 0.02, 0.1)
        return (if (low >= 0) maxOf(0.0, low - pad) else low - pad)..(high + pad)
    }
}

@Composable
private fun TargetChart(target: MedicationEfficacyDTO.Target, markers: MedicationEfficacyDTO.Markers) {
    val points = target.series.sortedBy { it.t }
    val pauseEdges = markers.pauses.flatMap { listOf(it.from, it.to ?: maxOf(points.last().t, it.from)) }
    val dates = points.map { it.t } + listOfNotNull(markers.start) + markers.doseChanges.map { it.at } + pauseEdges
    val band = target.referenceBand
    val domain = MedicationEfficacySection.domain(points.map { it.value } + listOfNotNull(band?.low, band?.high))
    val unit = target.unit.orEmpty()
    val range = localizedString("med.wirkung.legend.typicalRange")
    val lines = if (band == null) HLChartReferenceLines.none else HLChartReferenceLines.band(band.low, band.high, unit, range)
    val startWord = localizedString("med.wirkung.startMarker")
    val startTint = HLAccent.primary
    var selectedDate by remember { mutableStateOf<Instant?>(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, points) { it.t } }
    val descriptor = HLChartAX.singleSeries(
        title = localizedString("med.wirkung.chart.a11y"),
        summary = "",
        xAxisTitle = localizedString("med.wirkung.axis.date"),
        yAxisTitle = unit.ifEmpty { target.label },
        seriesName = target.label,
        points = points.mapIndexed { index, point -> HLChartAX.Point(index.toDouble(), point.value, HLDateFormat.date(point.t)) },
        yValueLabel = { listOf(RecordedNumber.statisticText(it, fractionDigits = 2), unit).filter(String::isNotEmpty).joinToString(" ") },
    )
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLChart(
            dates = dates.min()..dates.max(),
            domain = domain,
            ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
            unit = unit,
            modifier = Modifier.accessibilityChartDescriptor(descriptor),
            height = HLChartStyle.height(HLChartRole.side),
            behind = { proxy -> with(lines) { draw(proxy) } },
            overlay = { proxy ->
                Box(
                    Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }, announcement = { date ->
                        HLChartScrubber.nearest(date, points) { it.t }?.let { "${HLDateFormat.date(it.t)}, ${RecordedNumber.limitText(it.value)} $unit" }
                    }),
                ) {
                    with(lines) { Labels(proxy) }
                    if (selected == null) {
                        markers.start?.let {
                            Text(startWord, Modifier.clearAndSetSemantics {}.beside(proxy, it), Font.hlCaption2.weight(Font.Weight.semibold), HLText.secondary)
                        }
                    } else {
                        with(HLChartScrubber) {
                            HLScrubCallout(
                                HLDateFormat.date(selected.t), RecordedNumber.limitText(selected.value),
                                Modifier.align(Alignment.TopStart).overSelection(proxy, selected.t), target.unit,
                            )
                        }
                    }
                }
            },
        ) { proxy ->
            val width = HLChartGrid.thresholdWidth.toPx()
            fun rule(date: Instant, color: Color, dash: PathEffect? = null) =
                drawLine(color, Offset(proxy.x(date), 0f), Offset(proxy.x(date), size.height), width, pathEffect = dash)
            for (edge in pauseEdges) rule(edge, HLChartTints.seriesLow)
            val places = points.map { Offset(proxy.x(it.t), proxy.y(it.value)) }
            drawPath(monotonePath(places), HLChartTints.series, style = Stroke(HLChartStyle.lineWidth.toPx(), join = StrokeJoin.Round))
            val dot = sqrt(HLChartStyle.pointSymbolSize / PI).toFloat().dp.toPx()
            for (place in places) drawCircle(HLChartTints.series, dot, place)
            val dash = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray())
            for (change in markers.doseChanges) rule(change.at, HLChartTints.seriesMid, dash)
            markers.start?.let { rule(it, startTint) }
            if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.t, selected.value) }
        }
        HLChartLegend(
            listOfNotNull(
                markers.start?.let { HLChartLegend.Item(HLChartLegend.Mark.Line(startTint), startWord) },
                if (markers.doseChanges.isEmpty()) null else HLChartLegend.Item(HLChartLegend.Mark.Dashed(HLChartTints.seriesMid), localizedString("med.wirkung.legend.doseChange")),
                if (markers.pauses.isEmpty()) null else HLChartLegend.Item(HLChartLegend.Mark.Line(HLChartTints.seriesLow), localizedString("med.wirkung.legend.pause")),
                band?.let { HLChartLegend.Item(HLChartLegend.Mark.Dashed(HLReferenceLineStyle(lines.lines.first(), lines.tintsEdges).tint), range) },
            ),
        )
    }
}

@Composable
private fun BeforeAfterCard(target: MedicationEfficacyDTO.Target, minWeeksPerSide: Int) {
    val comparison = MedicationEfficacyComparison.of(target, minWeeksPerSide)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (comparison.means == null) HLSpace.xxs else HLSpace.xs)) {
        comparison.sentence?.let { sentence ->
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                comparison.direction?.let { Image(it.symbolName, Modifier.alignByBaseline(), HLTextRole.factLabel.font, HLTextRole.factLabel.color) }
                Text(sentence, if (comparison.isComparison) HLTextRole.prose else HLTextRole.factLabel, Modifier.alignByBaseline())
            }
        }
        comparison.means?.let {
            HLFactGroup {
                HLFactRow(localizedString("med.wirkung.beforeAfter.meanBefore"), it.before)
                HLFactRow(localizedString("med.wirkung.beforeAfter.meanAfter"), it.after)
            }
        }
        comparison.counts?.let { Text(it, HLTextRole.footnote) }
    }
}

@Composable
private fun AdherenceReadout(points: List<MedicationEfficacyDTO.AdherencePoint>) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
            Text(localizedString("med.wirkung.adherence.title"), HLTextRole.groupHeader)
            Text(localizedString("med.wirkung.adherence.caption", points.sumOf { it.taken }, points.sumOf { it.taken + it.missed }), HLTextRole.footnote)
        }
        HLSparkline(points.map { it.rate }, Modifier.size(96.dp, HLChartStyle.heightCompact))
    }

/** Another measurement or lab value to hold the medication against, and the way back to what the server finds. */
@Composable
private fun RetargetControl(options: MedicationEfficacyDTO.OverrideOptions, isOverride: Boolean, onSelectTarget: (EfficacyTargetSelection) -> Unit) {
    val metrics = localizedString("med.wirkung.retarget.metricsGroup")
    val labs = localizedString("med.wirkung.retarget.labsGroup")
    val reset = localizedString("med.wirkung.retarget.reset")
    Menu(
        content = {
            if (options.metrics.isNotEmpty()) Section(metrics) {
                for (metric in options.metrics) Button(metric.label) { onSelectTarget(EfficacyTargetSelection.Metric(metric.key)) }
            }
            if (options.biomarkers.isNotEmpty()) Section(labs) {
                for (biomarker in options.biomarkers) Button(biomarker.label) { onSelectTarget(EfficacyTargetSelection.Lab(biomarker.id)) }
            }
            if (isOverride) {
                Divider()
                Button(reset, "arrow.uturn.backward", ButtonRole.destructive) { onSelectTarget(EfficacyTargetSelection.Clear) }
            }
        },
        modifier = Modifier.testTag("med.wirkung.retarget"),
    ) { HLMenuLabel(localizedString("med.wirkung.retarget.label")) }
}

// inlined: EfficacyTargetCard, EfficacyTargetChart, EfficacyBeforeAfterCard, EfficacyAdherenceReadout, EfficacyRetargetControl: composables of the file
// inlined: HLSpace.xxs 2 of 3: the mark of the start stands above the plot without a gap of its own

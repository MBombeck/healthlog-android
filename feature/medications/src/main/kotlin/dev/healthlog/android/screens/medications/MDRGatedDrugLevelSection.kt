package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.AXChartDescriptor
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.pharmacokinetics.Glp1PK
import dev.healthlog.android.stores.MedicationDetailStore
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant
import kotlin.math.abs

/**
 * How much of a GLP-1 medication is in the body, as a curve without figures: an
 * estimate from the published pharmacokinetics, never a measurement and never a
 * dose that is suggested.
 */
@Composable
fun MDRGatedDrugLevelSection(store: MedicationDetailStore, drug: GLP1DrugCatalog.DrugRecord) {
    val section = store.drugLevelSection
    if (section is MedicationDetailStore.DrugLevelSection.Empty) return
    HLSectionHeader(localizedString("Estimated drug level"), rank = HLSectionRank.area)
    when (section) {
        is MedicationDetailStore.DrugLevelSection.Curve -> DrugLevelChart(drug, section.curve)
        else -> HLCard { Box(Modifier.fillMaxWidth().height(HLChartStyle.height(HLChartRole.side)), Alignment.Center) { HLInlineProgress() } }
    }
}

@Composable
private fun DrugLevelChart(drug: GLP1DrugCatalog.DrugRecord, curve: MedicationDetailStore.DrugLevelCurve) = HLCard {
    val samples = curve.samples.map { curve.asOf.addingTimeInterval(it.tHours * 3600) to it.concentration }
    val dates = samples.map { it.first } + curve.asOf
    val now = localizedString("Now")
    val rule = HLText.tertiary.opacity(0.6)
    val ink = HLText.primary
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        HLChart(
            dates = dates.min()..dates.max(),
            // Room under the line for the syringes at the doses.
            domain = 0.0..(samples.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1e-9) * 1.15,
            ticks = emptyList(),
            unit = "",
            modifier = Modifier.testTag("medication.drugLevel.chart").accessibilityChartDescriptor(drugLevelDescriptor(drug, curve)),
            height = HLChartStyle.height(HLChartRole.side),
            overlay = { proxy ->
                Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    Text(now, HLTextRole.footnote, Modifier.beside(proxy, curve.asOf).padding(horizontal = HLSpace.xs))
                    for (dose in curve.doses) if (dose.takenAt in dates.min()..dates.max()) {
                        Image("syringe.fill", Modifier.centered(proxy, dose.takenAt).padding(bottom = HLSpace.sm), Font.hlCaption2, HLText.primary)
                    }
                }
            },
        ) { proxy ->
            val x = proxy.x(curve.asOf)
            drawLine(
                rule, Offset(x, 0f), Offset(x, size.height), HLChartGrid.thresholdWidth.toPx(),
                pathEffect = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray()),
            )
            val line = monotonePath(samples.map { (date, value) -> Offset(proxy.x(date), proxy.y(value)) })
            drawPath(line, ink, style = Stroke(HLChartStyle.lineWidth.toPx(), join = StrokeJoin.Round))
            for (dose in curve.doses) if (dose.takenAt in dates.min()..dates.max()) drawCircle(ink, 3.5.dp.toPx(), Offset(proxy.x(dose.takenAt), proxy.y(0.0)))
        }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
            Text(localizedString("Educational estimate from EMA-published population pharmacokinetics. Not a measurement."), HLTextRole.footnote)
            HLSourcesLink(MedicalSourceTopic.Glp1Pharmacokinetics(drug.id.rawValue))
        }
    }
}

/** The word stands beside the line, on the side where it has room. */
internal fun Modifier.beside(proxy: HLChartProxy, date: Instant) = layout { measurable, constraints ->
    val text = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val x = proxy.x(date).toDouble().rounded().toInt()
    val left = if (x + text.width <= constraints.maxWidth) x else x - text.width
    layout(constraints.maxWidth, constraints.maxHeight) { text.place(left.coerceAtLeast(0), 0) }
}

private fun Modifier.centered(proxy: HLChartProxy, date: Instant) = layout { measurable, constraints ->
    val sign = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, constraints.maxHeight) {
        sign.place((proxy.x(date) - sign.width / 2).toDouble().rounded().toInt().coerceIn(0, maxOf(0, constraints.maxWidth - sign.width)), constraints.maxHeight - sign.height)
    }
}

/** The curve in words: no value is spoken, only whether it rises or falls. */
internal fun drugLevelDescriptor(drug: GLP1DrugCatalog.DrugRecord, curve: MedicationDetailStore.DrugLevelCurve): AXChartDescriptor {
    val samples = curve.samples
    return HLChartAX.singleSeries(
        title = localized("Estimated drug level — %@", drug.inn),
        summary = localized("Qualitative trend. Y axis without unit. Educational estimate."),
        xAxisTitle = localized("Date"),
        yAxisTitle = localized("Estimated level (relative)"),
        seriesName = drug.inn,
        points = samples.mapIndexed { index, sample ->
            HLChartAX.Point(index.toDouble(), sample.concentration, HLDateFormat.dateTime(curve.asOf.addingTimeInterval(sample.tHours * 3600)))
        },
        yValueLabel = { value ->
            val nearest = samples.indices.minByOrNull { abs(samples[it].concentration - value) }
            localized(
                when (nearest?.let { curve.phases.getOrNull(it) }) {
                    Glp1PK.ShotPhase.rising -> "rising"
                    Glp1PK.ShotPhase.peak -> "near peak"
                    Glp1PK.ShotPhase.fading -> "fading"
                    else -> "undetermined"
                },
            )
        },
    )
}

// inlined: DrugLevelChartView, DrugLevelLoadingPlaceholder, DisclaimerCaption, buildDescriptor, phaseLabel: composables and functions of the file
// inlined: t_loading_dc38: HLInlineProgress says it
// omitted: medication_druglevel_chart_level: the name of the axis in Apple's audio graph; the chart describes itself in one sentence

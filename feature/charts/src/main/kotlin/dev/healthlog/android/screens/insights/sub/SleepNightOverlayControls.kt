package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.ServerMeasurementType
import dev.healthlog.android.models.SleepNightOverlayGeometry
import dev.healthlog.android.models.SleepNightOverlayKind
import dev.healthlog.android.models.SleepNightOverlayLine
import dev.healthlog.android.models.SleepNightOverlayMetric
import dev.healthlog.android.models.SleepNightOverlays
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.styled
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import java.time.Instant

/** What can lie over the night: a chip for each course, a fact for each value that is one number. */
@Composable
fun SleepNightOverlayControls(overlays: SleepNightOverlays, shown: List<SleepNightOverlayKind>, units: UnitPreferences, toggle: (SleepNightOverlayKind) -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        if (overlays.lines.isNotEmpty()) {
            val group = localizedString("sleep.overlay.group")
            Text(group, HLTextRole.rowSubtitle)
            HLFlowLayout(Modifier.testTag("sleep.overlay.switches").semantics { contentDescription = group }, spacing = HLSpace.xs) {
                for (metric in overlays.lines) {
                    val slot = shown.indexOf(metric.kind).takeIf { it >= 0 }
                    HLChip(
                        SleepNightOverlayFormat.chipTitle(metric, slot, units),
                        isSelected = slot != null,
                        modifier = Modifier.testTag("sleep.overlay.${metric.kind.rawValue}"),
                        systemImage = slot?.let(SleepNightOverlayStyle::symbol),
                    ) { toggle(metric.kind) }
                }
            }
        }
        if (overlays.nightValues.isNotEmpty()) {
            Text(localizedString("sleep.overlay.nightValues"), HLTextRole.rowSubtitle)
            HLFactGroup(Modifier.testTag("sleep.overlay.nightValues")) {
                for (metric in overlays.nightValues) {
                    HLFactRow(SleepNightOverlayFormat.label(metric.kind), SleepNightOverlayFormat.value(metric, metric.nightValue ?: Double.NaN, units))
                }
            }
        }
    }
}

/** The first line is drawn through, the second dotted: both share one ink. */
object SleepNightOverlayStyle {
    fun symbol(slot: Int): String = if (slot == 0) "minus" else "ellipsis"

    /** [width] in pixels. */
    fun stroke(slot: Int, width: Float): Stroke {
        val scale = width / HLChartStyle.lineWidth.value
        return Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (slot == 0) null else PathEffect.dashPathEffect(floatArrayOf(scale, 4 * scale)))
    }
}

object SleepNightOverlayMarks {
    data class Mark(val id: Int, val at: Instant, val y: Double, val series: String, val slot: Int)

    /** Each line fills the height of the lanes in its own scale; a gap begins a new run. */
    fun marks(lines: List<SleepNightOverlayLine>, laneCount: Int): List<Mark> = buildList {
        lines.forEachIndexed { slot, line ->
            line.runs.forEachIndexed { index, run ->
                for (sample in run) {
                    add(Mark(size, sample.at, SleepNightOverlayGeometry.position(sample.value, `in` = line.domain, height = laneCount.toDouble()), "${line.kind.rawValue}-$index", slot))
                }
            }
        }
    }
}

object SleepNightOverlayFormat {
    fun label(kind: SleepNightOverlayKind): String = when (kind) {
        SleepNightOverlayKind.pulse -> localized("sleep.overlay.kind.pulse")
        SleepNightOverlayKind.hrv -> localized("sleep.overlay.kind.hrv")
        SleepNightOverlayKind.respiration -> localized("sleep.overlay.kind.respiration")
        SleepNightOverlayKind.spo2 -> localized("sleep.overlay.kind.spo2")
        SleepNightOverlayKind.skinTemperature -> localized("sleep.overlay.kind.skinTemperature")
        SleepNightOverlayKind.roomTemperature -> localized("sleep.overlay.kind.roomTemperature")
    }

    /** In the unit of the account; a type this build has no metric for keeps the unit of the server. */
    fun value(metric: SleepNightOverlayMetric, value: Double, units: UnitPreferences, bare: Boolean = false): String {
        val kind = ServerMeasurementType.entries.fromRawValue(metric.type)?.metricKind
        if (kind == null) {
            if (!value.isFinite()) return HLValueFormat.placeholder
            val number = HLValueFormat.number(value, fractionDigits = 0..1)
            return if (bare || metric.unit.isEmpty()) number else "$number ${metric.unit}"
        }
        val number = MetricValueFormatter.account(value, kind, units) { MetricValueFormatter.styled(it, style = kind.descriptor.formatStyle) }
        return if (bare || number == HLValueFormat.placeholder) number else "$number ${units.unitLabel(kind)}"
    }

    fun range(metric: SleepNightOverlayMetric, units: UnitPreferences): String? = metric.summary?.let {
        localized("sleep.overlay.range %@ %@", value(metric, it.min, units, bare = true), value(metric, it.max, units))
    }

    /** With its span once the line is drawn: the lanes have no scale for it. */
    fun chipTitle(metric: SleepNightOverlayMetric, slot: Int?, units: UnitPreferences): String {
        val name = label(metric.kind)
        val range = if (slot == null) null else range(metric, units)
        return if (range == null) name else "$name $range"
    }
}

// omitted: t_time_33b9: name of a mark in Swift Charts, which nobody reads

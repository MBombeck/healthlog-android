package dev.healthlog.android.screens.measurements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.ReadingBackground
import dev.healthlog.android.designsystem.ReadingBackgroundDisclosure
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.measurementRowLabel
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.ZoneId

internal object MeasurementRow {
    /** Source, night and naps of a sleep day, the clock where the reading was taken, and the note. */
    fun detailLine(`for`: Measurement, account: ZoneId = ProfileDay.timeZone): String? = HLRowDetail.text(
        `for`.source.measurementRowLabel, `for`.sleepSplit?.breakdownLine, zoneHint(`for`, account), `for`.note,
    )

    /**
     * "New York time 08:12": what the clock showed where the reading was taken,
     * when that is not the clock of the account. The list is written in the
     * account's zone, so that is what it is measured by; iOS 1.8.0 takes the phone's.
     */
    fun zoneHint(`for`: Measurement, account: ZoneId = ProfileDay.timeZone, defaults: UserDefaults = UserDefaults.standard): String? {
        val zone = ReadingTimeZone.awayZone(`for`.timeZone, at = `for`.recordedAt, device = account) ?: return null
        val clock = HLTimeFormat.shortTime(`for`.recordedAt, HLTimeFormat.current(defaults).formattingLocale, zone)
        return localized("measurement.row.readingZone %@ %@", ReadingTimeZone.placeName(zone), clock)
    }
}

/** One reading: when, what else is known about it, and the value. A locked one carries a lock. [title] where the card names the week already. */
@Composable
internal fun MeasurementRow(measurement: Measurement, units: UnitPreferences, modifier: Modifier = Modifier, title: String? = null) {
    val dateLine = title ?: HLDateFormat.dateTime(measurement.recordedAt, timeZone = ProfileDay.timeZone)
    val detail = MeasurementRow.detailLine(measurement)
    val value = MeasurementChronoModel.formattedValue(measurement, units)
    if (measurement.isServerDerivedReadOnly) {
        HLRow(dateLine, modifier, detail = detail, value = value, accessory = HLRowAccessory.Symbol("lock"))
    } else {
        HLHistoryRow(dateLine, value, modifier, detail)
    }
}

/** Edit and delete on the pull and in the long-press menu. The server's own rows have neither. The store offers the way back, so nothing is asked. */
@Composable
internal fun MeasurementSwipeActions(measurement: Measurement, onEdit: (Measurement) -> Unit, onDelete: suspend (Measurement) -> Unit, content: @Composable (row: Modifier) -> Unit) {
    if (measurement.isServerDerivedReadOnly) return content(Modifier)
    HlRowActions(HLDeleteAction.undoable { onDelete(measurement) }, HLRowEdit(HLControlWord.edit.text) { onEdit(measurement) }, content = content)
}

/** A reading that explains itself on a tap: app, device, way of recording, and why it is locked. The line above names the source. */
@Composable
internal fun MeasurementExplainedRow(measurement: Measurement, units: UnitPreferences, modifier: Modifier = Modifier, title: String? = null) =
    ReadingBackgroundDisclosure(ReadingBackground.of(measurement, namesSource = false, explainsLock = true), modifier) { row, note ->
        if (note == null) {
            MeasurementRow(measurement, units, row, title)
        } else {
            Column(row.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
                MeasurementRow(measurement, units, title = title)
                note()
            }
        }
    }

@Composable
internal fun MeasurementSwipeRow(measurement: Measurement, units: UnitPreferences, title: String?, onEdit: (Measurement) -> Unit, onDelete: suspend (Measurement) -> Unit) =
    MeasurementSwipeActions(measurement, onEdit, onDelete) { row -> MeasurementExplainedRow(measurement, units, row, title) }

/** The figures of a week or a month as they are written. */
internal class MeasurementSummaryRow(private val kind: MetricKind, items: List<Measurement>, private val units: UnitPreferences) {
    private val stats = SummaryStats.compute(items)
    private val unitSuffix = MetricValueFormatter.unitSuffix(kind, units)

    /** Null for kinds nobody can name: the count in the line below says what there is to say. */
    val meanText: String?
        get() {
            val mean = stats.mean ?: return null
            val unit = MetricDurationFormat.unit(unitSuffix, kind = kind)
            val value = formatMean(mean)
            return if (unit.isEmpty()) value else "$value $unit"
        }

    /** "72,0 bis 73,0 kg" */
    val rangeLine: String?
        get() {
            val min = stats.min ?: return null
            val max = stats.max ?: return null
            if (stats.secondaryMin != null && stats.secondaryMax != null) {
                return span(
                    MetricValueFormatter.formatBloodPressure(min, stats.secondaryMin, units), MetricValueFormatter.formatBloodPressure(max, stats.secondaryMax, units), unitSuffix,
                )
            }
            return span(format(min), format(max), MetricDurationFormat.unit(unitSuffix, kind = kind))
        }

    /** What stands on the row, with the names of the figures. */
    fun accessibilityLabel(period: String): String {
        if (stats.mean == null || stats.min == null || stats.max == null) return localized("%@, %lld entries", period, stats.count)
        return localized("measurements.bucket.a11y %@ %@ %@ %lld %@ %@", period, formatMean(stats.mean), unitSuffix, stats.count, format(stats.min), format(stats.max))
    }

    private fun formatMean(mean: Double): String =
        if (stats.secondaryMean != null) MetricValueFormatter.formatBloodPressure(mean, stats.secondaryMean, units) else format(mean)

    private fun format(value: Double): String = MetricDurationFormat.text(value, kind = kind) ?: MetricValueFormatter.formatScalar(value, kind, units)

    companion object {
        /** The two ends in the form of the language, with one unit. */
        fun span(low: String, high: String, unit: String): String {
            val range = if (low == high) low else HLNumberFormat.range(low, high)
            return if (unit.isEmpty()) range else "$range $unit"
        }
    }
}

/** A week or a month as one row: its name, how many readings and between what, and the mean. A tap opens the readings under it. */
@Composable
internal fun MeasurementSummaryRow(period: String, kind: MetricKind, items: List<Measurement>, units: UnitPreferences, isExpanded: Boolean, modifier: Modifier = Modifier, toggle: () -> Unit) {
    val row = MeasurementSummaryRow(kind, items, units)
    val hint = localizedString(if (isExpanded) "Double-tap to hide the entries" else "Double-tap to show the entries")
    val spoken = row.accessibilityLabel(period)
    HLRowButton(
        toggle,
        modifier.semantics {
            contentDescription = spoken
            onClick(hint) { toggle(); true }
        },
    ) {
        HLRow(
            period, Modifier.clearAndSetSemantics {}, detail = HLRowDetail.text(localizedString("%lld entries", items.size), row.rangeLine), value = row.meanText,
            accessory = HLRowAccessory.Expand(isExpanded),
        )
    }
}

/** The shape of the rows until the first answer is here. */
@Composable
internal fun MeasurementListSkeletonContent() = HLPage {
    HLCard(layout = HLCardLayout.rows) {
        repeat(8) {
            Row(Modifier.fillMaxWidth().heightIn(min = HLRowMetrics.minHeight), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
                    HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 14.dp)
                    HLSkeleton(HLSkeleton.Shape.capsule, width = 90.dp, height = 10.dp)
                }
                HLSkeleton(HLSkeleton.Shape.capsule, width = 64.dp, height = 14.dp)
            }
        }
    }
}

// inlined: measurementRowLabel, readOnlyReason, t_manual_bfb2, measurement_source_external, measurement_source_computed, t_import_e6ce, measurement_source_unknown, measurement_readonly_aggregate, measurement_readonly_explain: MeasurementSource+RowLabel.kt, beside the background of a reading that says them

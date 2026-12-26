package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.isHighFrequencyVital
import dev.healthlog.android.models.primaryValue
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.screens.insights.InsightsCategoryGroups
import dev.healthlog.android.screens.insights.InsightsMetricCategory
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.temporal.ChronoUnit

/** What the list of the latest readings of every kind shows: its groups, its order, and which readings are one line. */
internal object MeasurementChronoModel {
    sealed interface ChronoFilter {
        data object All : ChronoFilter

        /** The metrics that stand by themselves. */
        data object Core : ChronoFilter
        data class Category(val category: InsightsMetricCategory) : ChronoFilter

        val id: String
            get() = when (this) {
                All -> "all"
                Core -> "core"
                is Category -> category.rawValue
            }
        val accessibilityIdentifier: String
            get() = "measurements.chrono.chip.$id"
        val label: String
            get() = when (this) {
                All -> localized("All")
                Core -> localized("General")
                is Category -> category.label
            }
    }

    /** Never [ChronoFilter.All]. */
    fun filter(`for`: MetricKind): ChronoFilter = InsightsCategoryGroups.category(`for` = `for`)?.let { ChronoFilter.Category(it) } ?: ChronoFilter.Core

    /** "All" and every group with data; none at all without a reading. */
    fun chips(`for`: List<Measurement>): List<ChronoFilter> {
        if (`for`.isEmpty()) return emptyList()
        val there = `for`.mapTo(mutableSetOf()) { filter(`for` = it.kind) }
        return (listOf(ChronoFilter.Core) + InsightsMetricCategory.entries.map { ChronoFilter.Category(it) }).filter { it in there }.let { listOf(ChronoFilter.All) + it }
    }

    /** The newest first. Under "All" sleep is left out: unfiltered, the server answers with the single stages of a night. */
    fun rows(measurements: List<Measurement>, filter: ChronoFilter): List<Measurement> =
        measurements.filter { if (filter == ChronoFilter.All) it.kind != MetricKind.sleep else filter(`for` = it.kind) == filter }
            .sortedWith(compareByDescending<Measurement> { it.recordedAt }.thenByDescending { it.id })

    /** One line: a reading, or several a watch took within the same minute. */
    sealed interface ChronoEntry {
        data class Single(val measurement: Measurement) : ChronoEntry

        /** The newest first; [representative] is the newest. Nothing is thrown away. */
        data class Collapsed(override val representative: Measurement, override val samples: List<Measurement>) : ChronoEntry

        val id: String
            get() = when (this) {
                is Single -> measurement.id
                is Collapsed -> "collapsed-${representative.id}"
            }
        val representative: Measurement
            get() = when (this) {
                is Single -> measurement
                is Collapsed -> representative
            }
        val samples: List<Measurement>
            get() = when (this) {
                is Single -> listOf(measurement)
                is Collapsed -> samples
            }

        /** Only one reading of the person's own can be changed from its line. */
        val editableMeasurement: Measurement?
            get() = (this as? Single)?.measurement?.takeUnless { it.isServerDerivedReadOnly }
    }

    fun replacing(updated: Measurement, matching: String, `in`: List<Measurement>): List<Measurement> = `in`.map { if (it.id == matching) updated else it }

    /** The rows, with neighbours of one minute and one kind as one line where a watch takes that kind all the time. */
    fun entries(measurements: List<Measurement>, filter: ChronoFilter): List<ChronoEntry> {
        val sorted = rows(measurements, filter)
        val result = mutableListOf<ChronoEntry>()
        var index = 0
        while (index < sorted.size) {
            val head = sorted[index]
            // A minute is the same in every zone.
            val minute = head.recordedAt.truncatedTo(ChronoUnit.MINUTES)
            val run = if (!head.kind.isHighFrequencyVital) {
                listOf(head)
            } else {
                sorted.subList(index, sorted.size).takeWhile { it.kind == head.kind && it.recordedAt.truncatedTo(ChronoUnit.MINUTES) == minute }
            }
            result += if (run.size >= 2) ChronoEntry.Collapsed(head, run) else ChronoEntry.Single(head)
            index += run.size
        }
        return result
    }

    /** "46 bpm · 10×", "45 to 48 bpm · 10×" */
    fun collapsedValueLabel(`for`: List<Measurement>, unit: String): String = "${collapsedValue(`for`, unit)} ${localized("· %lld×", `for`.size)}"

    /** Without the number, for a row whose detail says "10 measurements this minute" already: with both the range was cut. */
    fun collapsedValue(`for`: List<Measurement>, unit: String): String {
        val values = `for`.map { it.primaryValue }
        val low = (values.minOrNull() ?: 0.0).rounded().toInt()
        val high = (values.maxOrNull() ?: 0.0).rounded().toInt()
        val suffix = if (unit.isEmpty()) "" else " $unit"
        return "${if (low == high) "$low" else HLNumberFormat.range("$low", "$high")}$suffix"
    }

    /** The value with its unit as every list writes it. The rows of the server are canonical, glucose too. */
    fun formattedValue(measurement: Measurement, units: UnitPreferences): String {
        MetricDurationFormat.text(measurement.primaryValue, kind = measurement.kind)?.let { return it }
        val value = MetricValueFormatter.formattedValue(measurement, units)
        val suffix = MetricValueFormatter.unitSuffix(measurement.kind, units)
        return if (suffix.isEmpty()) value else "$value $suffix"
    }
}

package dev.healthlog.android.screens.charts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.util.localized

/** Min, mean, max and median of the period. The raster is [HLStatGrid]; this only turns the numbers into its cells. */
data class StatsRow(
    val stats: SeriesStats?,
    val median: Double?,
    val unit: String,
    /** Null: the number as it is, without a conversion. */
    val kind: MetricKind? = null,
    val units: UnitPreferences = UnitPreferences.standard,
    /** Without a [kind]: the decimals of an own metric. */
    val fractionDigits: IntRange = 0..1,
) {
    /** Also for a page that stacks two rows in one grid. */
    val cells: List<HLStatCell>
        get() {
            val stats = stats ?: return emptyList()
            // A length of time names its units itself.
            val cellUnit = kind?.let { MetricDurationFormat.cellUnit(unit, kind = it) } ?: unit
            return boxes(stats, median, ::format).map { HLStatCell(label = it.label, value = it.value, unit = cellUnit) }
        }

    data class Box(val label: String, val value: String) {
        val id: String get() = label
    }

    /** As exact as the figure above and the callout, or the page would contradict itself. */
    private fun format(value: Double): String {
        val kind = kind ?: return HLValueFormat.number(value, fractionDigits = fractionDigits)
        MetricDurationFormat.cell(value, kind = kind)?.let { return it }
        return MetricValueFormatter.formatScalar(value, kind, units, MetricValueFormatter.GlucoseSourceState.seriesPreConvertedGlucose)
    }

    companion object {
        /** From the accessibility sizes on two by two. */
        fun stacks(size: DynamicTypeSize): Boolean = HLStatGrid.stacks(size)

        fun boxes(stats: SeriesStats, median: Double?, format: (Double) -> String): List<Box> = listOfNotNull(
            Box(localized("Min"), format(stats.min)),
            Box(localized("chart.stat.mean"), format(stats.mean)),
            Box(localized("Max"), format(stats.max)),
            median?.let { Box(localized("chart.stat.median"), format(it)) },
        )
    }
}

/** The body of the view. Nothing without numbers. */
@Composable
fun StatsRow(row: StatsRow, modifier: Modifier = Modifier) {
    if (row.stats != null) HLStatGrid(row.cells, modifier)
}
// omitted: StatBox: another name for HLStatTile, which nobody here uses

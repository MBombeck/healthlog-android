package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.text
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** A record beside the usual range of its measure, all in the unit of the account. */
data class RecordBenchmarkBand(val low: Double, val high: Double, val value: Double, val unit: String, val sourceLabel: String) {
    enum class Region(override val rawValue: String) : RawRepresentable { below("below"), inside("inside"), above("above") }

    val region: Region
        get() = when {
            value < low -> Region.below
            value > high -> Region.above
            else -> Region.inside
        }

    val summary: String
        get() = when (region) {
            Region.inside -> localized("records.comparison.insideBand")
            Region.below -> localized("records.comparison.belowCentered")
            Region.above -> localized("records.comparison.aboveCentered")
        }

    val formattedRange: String get() = withUnit(HLNumberFormat.range(format(low), format(high)))
    val formattedValue: String get() = withUnit(format(value))
    val formattedHigh: String get() = withUnit(format(high))

    private fun withUnit(text: String) = if (unit.isEmpty()) text else "$text $unit"

    val domain: ClosedFloatingPointRange<Double>
        get() {
            val lo = minOf(low, value)
            val hi = maxOf(high, value)
            val pad = maxOf(hi - lo, 1.0) * 0.08
            return (lo - pad)..(hi + pad)
        }

    /** Where [of] stands on a bar of this [width]. */
    fun position(of: Double, width: Double): Double? {
        val span = domain.endInclusive - domain.start
        return if (span > 0 && of.isFinite()) (of - domain.start) / span * width else null
    }

    companion object {
        /** Null without a range that can be drawn, or for a range in another unit than the record: the two would not stand on one bar. */
        operator fun invoke(record: PersonalRecordDTO, units: UnitPreferences): RecordBenchmarkBand? {
            val benchmark = record.benchmark?.takeIf { it.isDrawable && record.value.isFinite() } ?: return null
            val benchmarkUnit = benchmark.unit.trim()
            if (benchmarkUnit.isNotEmpty() && !record.unit.trim().equals(benchmarkUnit, ignoreCase = true)) return null
            val transform = record.accountTransform(units)
            val edges = listOf(transform.display(benchmark.low), transform.display(benchmark.high)).sorted()
            return RecordBenchmarkBand(edges[0], edges[1], value = record.displayValue(units), unit = record.displayUnit(units), sourceLabel = benchmark.sourceLabel)
        }

        fun format(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..1)
    }
}

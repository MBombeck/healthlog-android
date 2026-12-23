package dev.healthlog.android.screens.charts

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.models.UnitFamily
import dev.healthlog.android.models.unitFamily
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** The axes of the metric chart: the time covers the chosen period, the values end on a grid line. */
object MetricChartScale {
    // MARK: Date axis

    /**
     * From the first day of the period to [now]: the axis follows the choice,
     * not the data. "All" starts at the first reading. A later reading widens it.
     */
    fun xDomain(
        `for`: ChartDetailRange,
        dates: List<Instant>,
        now: Instant,
        calendar: Calendar = Calendar.current,
    ): ClosedRange<Instant>? {
        val upper = maxOf(now, dates.maxOrNull() ?: now)
        val lower = if (`for` == ChartDetailRange.all) {
            dates.minOrNull()
        } else {
            HLTimeRange.of(days = `for`.rawValue)?.start(endingAt = now, calendar = calendar)
        }
        if (lower == null || lower >= upper) return null
        return minOf(lower, dates.minOrNull() ?: lower)..upper
    }

    /** The readings alone, a day wide at least. */
    fun dataDomain(dates: List<Instant>): ClosedRange<Instant> {
        val first = dates.minOrNull() ?: HLClock.now()
        val last = maxOf(dates.maxOrNull() ?: first, first.plusSeconds(24 * 3600))
        return first..last
    }

    // MARK: Value axis

    /** Both ends on the grid and a step of room above the highest value. A percentage stops at 100. */
    fun yDomain(values: List<Double>, capsAtHundred: Boolean = false): ClosedFloatingPointRange<Double> {
        val finite = values.filter { it.isFinite() }
        val low = finite.minOrNull() ?: return 0.0..1.0
        val high = finite.maxOrNull() ?: return 0.0..1.0
        val step = gridStep(span = high - low, magnitude = maxOf(abs(high), abs(low)))
        var lower = floor(low / step) * step
        var upper = (floor(high / step) + 1) * step
        if (low >= 0) lower = maxOf(0.0, lower)
        if (capsAtHundred && high <= 100) upper = minOf(upper, 100.0)
        return if (lower < upper) lower..upper else lower..(lower + step)
    }

    /** The one rule for the card and the full screen. */
    fun valueDomain(
        points: List<SeriesPoint>,
        references: List<SeriesReferenceLine>,
        kind: MetricKind,
        unit: String,
        useLog: Boolean,
    ): ClosedFloatingPointRange<Double> {
        if (useLog) return MetricChartMath.logDomain(points, including = references)
        if (MetricDurationFormat.isDuration(kind)) {
            return MetricDurationFormat.hourDomain(values = points.map { it.value } + references.map { it.value })
        }
        val caps = capsAtHundred(unit = unit)
        return widened(
            yDomain(
                values = points.flatMap { listOfNotNull(it.value, it.secondary) } + references.map { it.value },
                capsAtHundred = caps,
            ),
            toSpan = minimumSpan(kind, unit = unit),
            capsAtHundred = caps,
        )
    }

    /** The least height, so a calm series stays calm: 1.6 kg in a month is no alarm. Null leaves the axis to the data. */
    fun minimumSpan(`for`: MetricKind, unit: String): Double? = when (`for`) {
        // Kilograms only, a series in pounds keeps its own fit.
        MetricKind.weight -> if (unit.trimmingWhitespaces() == "kg") 4.0 else null
        MetricKind.pulse, MetricKind.restingHeartRate, MetricKind.walkingHeartRate, MetricKind.averageHeartRate -> 20.0
        MetricKind.spo2 -> 10.0
        else -> null
    }

    /** Widened around its middle, never below zero and as a percentage never above 100. */
    fun widened(
        domain: ClosedFloatingPointRange<Double>,
        toSpan: Double?,
        capsAtHundred: Boolean = false,
    ): ClosedFloatingPointRange<Double> {
        if (toSpan == null || toSpan <= 0 || domain.endInclusive - domain.start >= toSpan) return domain
        val middle = (domain.start + domain.endInclusive) / 2
        var lower = middle - toSpan / 2
        var upper = middle + toSpan / 2
        if (capsAtHundred && upper > 100) {
            lower -= upper - 100
            upper = 100.0
        }
        if (domain.start >= 0 && lower < 0) {
            upper -= lower
            lower = 0.0
        }
        return snapped(
            lower..upper,
            step = gridStep(span = toSpan, magnitude = maxOf(abs(lower), abs(upper))),
            capsAtHundred = capsAtHundred,
        )
    }

    /** Both ends on the grid, so the top and the bottom carry a tick. */
    fun snapped(domain: ClosedFloatingPointRange<Double>, step: Double, capsAtHundred: Boolean = false): ClosedFloatingPointRange<Double> {
        if (step <= 0 || !step.isFinite()) return domain
        var lower = floor(domain.start / step) * step
        var upper = ceil(domain.endInclusive / step) * step
        if (domain.start >= 0) lower = maxOf(0.0, lower)
        if (capsAtHundred && domain.endInclusive <= 100) upper = minOf(upper, 100.0)
        return if (lower < upper) lower..upper else domain
    }

    /** 1, 2, 2.5 or 5 times a power of ten, about four steps in the span. A flat series takes a twentieth of its value. */
    fun gridStep(span: Double, magnitude: Double): Double {
        val raw = if (span > 0) span / 4 else maxOf(magnitude / 20, 0.1)
        val power = 10.0.pow(floor(log10(raw)))
        val fraction = raw / power
        val nice = when {
            fraction <= 1 -> 1.0
            fraction <= 2 -> 2.0
            fraction <= 2.5 -> 2.5
            fraction <= 5 -> 5.0
            else -> 10.0
        }
        return nice * power
    }

    /** The smallest such step with a tick on both ends and at most [maximumParts] between. Null when there is none. */
    fun tickStep(`for`: ClosedFloatingPointRange<Double>, maximumParts: Int = 6): Double? {
        val domain = `for`
        val span = domain.endInclusive - domain.start
        if (span <= 0 || !span.isFinite()) return null
        val start = 10.0.pow(floor(log10(span / maximumParts)))
        for (power in listOf(start, start * 10)) {
            for (factor in listOf(1.0, 2.0, 2.5, 5.0)) {
                val step = factor * power
                val parts = span / step
                if (parts > maximumParts + 1e-9) continue
                if (isMultiple(domain.start, of = step) && isMultiple(domain.endInclusive, of = step)) return step
            }
        }
        return null
    }

    /**
     * The distance between two ticks. Swift: an `AxisMarkValues` with
     * `.stride(by:)`. Null where iOS lets the system choose: on a logarithmic
     * axis and at the accessibility sizes.
     */
    fun axisValues(domain: ClosedFloatingPointRange<Double>, kind: MetricKind, useLog: Boolean, isAccessibilitySize: Boolean): Double? {
        if (MetricDurationFormat.isDuration(kind)) return 1.0
        if (useLog || isAccessibilitySize) return null
        return tickStep(domain)
    }

    private fun isMultiple(value: Double, of: Double): Boolean {
        val ratio = value / of
        return abs(ratio - ratio.rounded()) < 1e-6
    }

    fun capsAtHundred(unit: String): Boolean = unit.trimmingWhitespaces() == "%"
}

// MARK: Durations

/** Sleep is a length of time: hours as a decimal in the series, "7 Std. 12 Min." on the page. */
object MetricDurationFormat {
    fun isDuration(kind: MetricKind): Boolean = kind == MetricKind.sleep

    fun text(hours: Double, locale: Locale = Locale.getDefault()): String = HLTimeFormat.duration(hours * 3600, locale = locale)

    /** "6:47", for a cell and a tick. */
    fun clock(hours: Double): String {
        val minutes = (maxOf(0.0, hours) * 60).rounded().toInt()
        return String.format(Locale.ROOT, "%d:%02d", minutes / 60, minutes % 60)
    }

    /** Null when the kind is no duration, like the others with a kind. */
    fun clock(value: Double, kind: MetricKind): String? = if (isDuration(kind)) clock(hours = value) else null

    fun text(value: Double, kind: MetricKind): String? = if (isDuration(kind)) text(hours = value) else null

    /** None for a duration, its text names its units. */
    fun unit(unit: String, kind: MetricKind): String = if (isDuration(kind)) "" else unit

    /** Whether the unit names a scale ("von 21"): it belongs to the main value and not to every tick. */
    fun isScale(kind: MetricKind): Boolean = kind.unitFamily == UnitFamily.strainScale

    /** What stands above the axis. */
    fun axisUnit(unit: String, kind: MetricKind): String {
        if (isDuration(kind)) return localized("unit.hours.short")
        return if (isScale(kind)) "" else unit
    }

    /** Hours over minutes, for a narrow cell. */
    fun cell(hours: Double, locale: Locale = Locale.getDefault()): String =
        HLTimeFormat.durationParts(hours * 3600, locale = locale).joinToString("\n")

    fun cell(value: Double, kind: MetricKind): String? = if (isDuration(kind)) cell(hours = value) else null

    fun cellUnit(unit: String, kind: MetricKind): String = if (isDuration(kind) || isScale(kind)) "" else unit

    /** The whole hour, its word stands above the axis. */
    fun axisLabel(hours: Double): String = HLValueFormat.number(hours.rounded(), fractionDigits = 0..0)

    /** Whole hours, [minimumHourSpan] of them at least. */
    fun hourDomain(values: List<Double>): ClosedFloatingPointRange<Double> {
        val finite = values.filter { it.isFinite() }
        val low = finite.minOrNull() ?: return 0.0..minimumHourSpan
        val high = finite.maxOrNull() ?: return 0.0..minimumHourSpan
        var lower = floor(low)
        var upper = maxOf(ceil(high), lower + 1)
        val missing = minimumHourSpan - (upper - lower)
        if (missing > 0) {
            lower -= floor(missing / 2)
            upper = lower + maxOf(upper - lower, minimumHourSpan)
        }
        if (lower < 0) {
            upper -= lower
            lower = 0.0
        }
        return lower..upper
    }

    const val minimumHourSpan = 3.0
}
// omitted: MetricChartHeight, wideShare: needs the sizes of designsystem, belongs to the charts module

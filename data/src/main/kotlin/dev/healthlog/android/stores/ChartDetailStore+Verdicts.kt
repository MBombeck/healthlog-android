package dev.healthlog.android.stores

import dev.healthlog.android.models.AnalyticsRangeTrend
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesChange
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.UnitFamily
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.unitFamily

/** The lines the server asks for, in the unit of the chart. */
fun ChartDetailStore.plotReferenceLines(units: UnitPreferences): List<SeriesReferenceLine> {
    if (kind == MetricKind.unknown) return emptyList()
    return series?.referenceLines.orEmpty().map { line ->
        if (kind.unitFamily == null) line else line.copy(value = convertSeriesValue(line.value, units))
    }
}

/** What the page says about the change over its range. None while it shows a stored state: a verdict carries no age of its own, so it waits for the answer. */
val ChartDetailStore.rangeChange: RangeChange?
    get() {
        if (storedStateFrom != null) return null
        val current = rangeTrend?.takeIf { it.windowDays == range.rawValue }?.value
        return ChartDetailStore.rangeChange(series = series, rangeTrend = ChartDetailStore.usableRangeTrend(current, kind))
    }

/** An older server answers in stored units, which for glucose nobody can tell apart. */
internal fun ChartDetailStore.Companion.usableRangeTrend(trend: AnalyticsRangeTrend?, kind: MetricKind): AnalyticsRangeTrend? =
    trend?.takeIf { it.isInAccountUnit || kind.unitFamily != UnitFamily.glucose }

internal fun ChartDetailStore.Companion.rangeChange(series: MeasurementSeries?, rangeTrend: AnalyticsRangeTrend?): RangeChange? {
    val shown = rangeTrend?.shownChange ?: return rangeChange(series)
    return RangeChange(
        delta = shown.delta,
        sentiment = agreeingSentiment(series?.change, trend = shown.trend),
        basis = RangeChange.Basis.priorWindow,
        trend = shown.trend,
        inAccountUnit = rangeTrend.isInAccountUnit,
        unit = rangeTrend.unit,
    )
}

/** The verdict was made for one direction. It says nothing about the other. */
internal fun ChartDetailStore.Companion.agreeingSentiment(change: SeriesChange?, trend: TrendIndicator): TrendSentiment? {
    if (change == null || !change.delta.isFinite()) return null
    return when (trend) {
        TrendIndicator.up -> change.sentiment.takeIf { change.delta > 0 }
        TrendIndicator.down -> change.sentiment.takeIf { change.delta < 0 }
        TrendIndicator.flat, TrendIndicator.unknown -> null
    }
}

internal fun ChartDetailStore.Companion.rangeChange(series: MeasurementSeries?): RangeChange? {
    if (series == null) return null
    val change = series.change
    if (change != null && change.delta.isFinite()) {
        return RangeChange(delta = change.delta, sentiment = change.sentiment, basis = RangeChange.Basis.firstToLastDay)
    }
    // Such a server left it out on purpose.
    if (series.carriesServerVerdicts) return null
    return priorHalfDelta(series.points)?.let { RangeChange(delta = it, sentiment = null, basis = RangeChange.Basis.priorHalf) }
}

/** The later half against the earlier one. Null under four points. */
internal fun ChartDetailStore.Companion.priorHalfDelta(points: List<SeriesPoint>): Double? {
    if (points.size < 4) return null
    val half = points.size / 2
    fun mean(part: List<SeriesPoint>): Double = part.fold(0.0) { sum, point -> sum + point.value } / part.size
    return mean(points.drop(half)) - mean(points.take(half))
}

data class RangeChange(
    val delta: Double,
    /** Null: a neutral colour. */
    val sentiment: TrendSentiment?,
    val basis: Basis,
    /** The server's direction. Null: the sign of [delta]. */
    val trend: TrendIndicator? = null,
    /** Then [delta] is shown as sent. */
    val inAccountUnit: Boolean = false,
    val unit: String? = null,
) {
    /** What is compared with what. */
    enum class Basis { firstToLastDay, priorHalf, priorWindow }

    /** The name of the symbol on iOS. */
    val symbol: String
        get() = when (trend) {
            TrendIndicator.up -> "arrow.up"
            TrendIndicator.down -> "arrow.down"
            TrendIndicator.flat -> "minus"
            TrendIndicator.unknown, null -> if (delta > 0) "arrow.up" else if (delta < 0) "arrow.down" else "minus"
        }
}

internal val MeasurementSeries.carriesServerVerdicts: Boolean
    get() = direction != null || change != null || referenceLines != null

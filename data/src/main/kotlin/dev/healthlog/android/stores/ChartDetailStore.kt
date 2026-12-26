package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AnalyticsRangeTrend
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.isSyntheticServerRow
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.UnitFamily
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayDelta
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.transform
import dev.healthlog.android.models.unitFamily
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MetricStatusDTO
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.Job

/** One chart page: range, source, series and what the server says about them. It lives as long as the page. */
class ChartDetailStore(
    val kind: MetricKind,
    internal val measurementsRepo: MeasurementsRepository,
    internal val insightsRepo: MetricInsightsRepository,
    /** For the body mass index, which is worked out from the weight. */
    internal val heightCmProvider: (() -> Double?)? = null,
    /** The server's latest body mass index. Without one the one worked out from the weight stays. */
    internal val serverBMIProvider: (() -> ServerLatestReading?)? = null,
) : LogoutClearable {
    // MARK: - Inputs

    private var rangeState by mutableStateOf(ChartDetailRange.month)
    var range: ChartDetailRange
        get() = rangeState
        set(value) {
            if (value != rangeState) queryKeyVersion += 1
            rangeState = value
        }
    private var sourceFilterState: MeasurementSource? by mutableStateOf(null)

    /** Null: every source. */
    var sourceFilter: MeasurementSource?
        get() = sourceFilterState
        set(value) {
            if (value != sourceFilterState) queryKeyVersion += 1
            sourceFilterState = value
        }
    var useLogScale by mutableStateOf(false)
    var partOfDayChart by mutableStateOf(PartOfDayChart())
        internal set

    // MARK: - Outputs

    var series: MeasurementSeries? by mutableStateOf(null)
        internal set
    var metricSummary: MetricSummary? by mutableStateOf(null)
        internal set

    /** With the window it was read for: another range never shows it. */
    var rangeTrend: WindowTrend? by mutableStateOf(null)
        internal set

    /** When the state on the page was stored, while it is the one of an earlier read, see [showStoredStateIfEmpty]. */
    var storedStateFrom: Instant? by mutableStateOf(null)
        internal set

    /** When the answer of the server took the place of a stored state. Null on a page that never showed one, see [pageAgeLine]. */
    internal var storedStateGaveWayAt: Instant? by mutableStateOf(null)
    var isLoading by mutableStateOf(false)
        internal set
    var error: HLError? by mutableStateOf(null)
        internal set
    var dataState: MetricDataState by mutableStateOf(MetricDataState.Unknown)
        internal set

    /** The readings behind the chart, as the list below it shows them. */
    var recentInRange: List<Measurement> by mutableStateOf(emptyList())
        internal set
    internal var recentPageCapLimit: Int? by mutableStateOf(null)

    /** The last reading of all, whatever the range. */
    var latestRawMeasurement: Measurement? by mutableStateOf(null)
        internal set

    /** True when it was made of the points of the series, which come in the unit of the account. A reading is mg/dL. */
    internal var latestRawIsInSeriesUnit by mutableStateOf(false)
    var sourceCountsForRange: List<SourceCount> by mutableStateOf(emptyList())
        internal set

    data class SourceCount(val source: MeasurementSource, val count: Int, val latest: Instant?) {
        val id: String
            get() = source.rawValue
    }

    /** A tuple in Swift. */
    data class WindowTrend(val windowDays: Int, val value: AnalyticsRangeTrend)

    private var queryKeyVersion by mutableStateOf(0)

    /** Changes with everything that needs another load. */
    val queryKey: String
        get() = "${kind.rawValue}-${range.rawValue}-${sourceFilter?.rawValue ?: "all"}-v$queryKeyVersion"

    internal var loadTask: Job? = null

    /** Only the newest load may end the spinner. */
    internal var loadGeneration = 0

    internal fun supersedeLoad(): Int {
        loadTask?.cancel()
        loadGeneration += 1
        return loadGeneration
    }

    internal fun recordLoadFailure(failure: Exception) {
        error = failure.asHLError()
    }

    /** An empty series proves that there is nothing. Without a series the failed page is a failed load. */
    internal fun settleEmptyAfterFailedPage(failure: Exception) {
        dataState = MetricDataState.Empty(EmptyReason.NoData)
        if (series == null) recordLoadFailure(failure)
    }

    // MARK: - Convenience derived state

    /** iOS lays the steps the phone counted today over this one. */
    val displaySeries: MeasurementSeries?
        get() = series

    /** The unit of the series, which the server chose. */
    val displayUnit: String
        get() = series?.resolvedUnit(kind) ?: kind.unit

    /** The label beside a value of the page. Glucose comes converted, everything else is converted here. */
    fun displayUnit(units: UnitPreferences): String =
        if (kind.unitFamily == UnitFamily.glucose) displayUnit else units.transform(kind).suffix ?: displayUnit

    /** A difference has no offset: one degree Celsius is 1.8 Fahrenheit and not 33.8. */
    fun convertDelta(delta: Double, units: UnitPreferences): Double =
        if (kind.unitFamily == UnitFamily.glucose) delta else units.displayDelta(delta, kind = kind)

    fun displayDelta(of: RangeChange, units: UnitPreferences): Double = if (of.inAccountUnit) of.delta else convertDelta(of.delta, units)

    fun displayUnit(of: RangeChange, units: UnitPreferences): String = of.unit.takeIf { of.inAccountUnit } ?: displayUnit(units)

    fun convertSeriesValue(value: Double, units: UnitPreferences): Double =
        if (kind.unitFamily == UnitFamily.glucose) value else units.displayValue(value, kind = kind)

    fun accessibilitySeries(units: UnitPreferences): MeasurementSeries {
        val plotted = plotPoints(units)
        val stats = displaySeries?.stats
            ?: return MeasurementSeries(kind = kind, points = plotted, stats = MetricChartMath.statsFor(plotted))
        val converted = SeriesStats(
            mean = convertSeriesValue(stats.mean, units),
            min = convertSeriesValue(stats.min, units),
            max = convertSeriesValue(stats.max, units),
            stdDev = convertDelta(stats.stdDev, units),
            count = stats.count,
        )
        return MeasurementSeries(kind = kind, points = plotted, stats = converted)
    }

    fun plotPoints(units: UnitPreferences): List<SeriesPoint> = plotPoints(chartPoints, units)

    /** In the account's unit, like the axis they stand on. */
    fun plotPoints(points: List<SeriesPoint>, units: UnitPreferences): List<SeriesPoint> {
        if (kind.unitFamily == null || kind.unitFamily == UnitFamily.glucose) return points
        return points.map { point ->
            point.copy(value = convertSeriesValue(point.value, units), secondary = point.secondary?.let { convertSeriesValue(it, units) })
        }
    }

    /** The account's units, with the glucose of the series. */
    fun effectiveUnits(units: UnitPreferences): UnitPreferences {
        val seriesUnit = GlucoseUnit.of(serverToken = series?.unit)
        return if (kind.unitFamily == UnitFamily.glucose && seriesUnit != null) units.copy(glucose = seriesUnit) else units
    }

    /** The summary is stored units for every kind, glucose too. */
    fun convertSummaryValue(value: Double, units: UnitPreferences): Double = effectiveUnits(units).displayValue(value, kind = kind)

    /** A difference of two of them: without the 32 of a temperature. iOS 1.7 shows a tenth of a degree more as "+32.2 °F". */
    fun convertSummaryDelta(delta: Double, units: UnitPreferences): Double = effectiveUnits(units).displayDelta(delta, kind = kind)

    fun summaryDisplayUnit(units: UnitPreferences): String = effectiveUnits(units).transform(kind).suffix ?: displayUnit

    /** Without a series: the readings themselves. */
    val chartPoints: List<SeriesPoint>
        get() = chartPoints(series = displaySeries, recent = recentInRange)

    val latestPoint: SeriesPoint?
        get() {
            if (kind == MetricKind.bmi) bmiLatestPoint(server = serverBMIProvider?.invoke(), derived = latestRawMeasurement)?.let { return it }
            val point = latestRawMeasurement?.takeIf { kind != MetricKind.steps }?.asLatestSeriesPoint ?: return displaySeries?.points?.lastOrNull()
            return if (latestRawIsInSeriesUnit) point else inSeriesUnit(point, kind, seriesUnit = series?.unit)
        }

    /** The stored reading behind [latestPoint], for what only a stored one knows. Null for a day's total, the body mass index and a point of the curve. */
    val headlineReading: Measurement?
        get() = latestRawMeasurement?.takeIf {
            kind != MetricKind.steps && kind != MetricKind.bmi && !latestRawIsInSeriesUnit && (kind == MetricKind.sleep || !it.isSyntheticServerRow)
        }

    /** For servers that send no change. The page reads [rangeChange]. */
    val deltaVsPriorWindow: Double?
        get() = priorHalfDelta(series?.points.orEmpty())

    /** Per day over the full series. */
    val stats: SeriesStats?
        get() {
            series?.dayStats?.primary?.let { return it.seriesStats }
            series?.let { return it.stats }
            return chartPoints.takeIf { it.isNotEmpty() }?.let { MetricChartMath.statsFor(it) }
        }

    val diastolicStats: SeriesStats?
        get() {
            if (kind != MetricKind.bloodPressure) return null
            series?.dayStats?.secondary?.let { return it.seriesStats }
            val dia = series?.points.orEmpty().mapNotNull { it.secondary }
            if (dia.isEmpty()) return null
            return SeriesStats(mean = dia.fold(0.0, Double::plus) / dia.size, min = dia.min(), max = dia.max(), stdDev = 0.0, count = dia.size)
        }

    val diastolicMedian: Double?
        get() {
            if (kind != MetricKind.bloodPressure) return null
            series?.dayStats?.secondary?.let { return it.median }
            return median(of = series?.points.orEmpty().mapNotNull { it.secondary })
        }

    val median: Double?
        get() = series?.dayStats?.primary?.median ?: median(of = (series?.points ?: chartPoints).map { it.value })

    /** iOS lets the store go with its page. Here a page may still be on its way out. */
    override fun clearOnLogout() {
        loadTask?.cancel()
        loadTask = null
        loadGeneration += 1
        rangeState = ChartDetailRange.month
        sourceFilterState = null
        useLogScale = false
        partOfDayChart = PartOfDayChart()
        series = null
        storedStateFrom = null
        storedStateGaveWayAt = null
        metricSummary = null
        rangeTrend = null
        isLoading = false
        error = null
        dataState = MetricDataState.Unknown
        recentInRange = emptyList()
        recentPageCapLimit = null
        latestRawMeasurement = null
        latestRawIsInSeriesUnit = false
        sourceCountsForRange = emptyList()
        queryKeyVersion = 0
    }

    companion object {
        /** Glucose is the one kind the server converts in a series, and the page reads the last value in the unit of it. */
        fun inSeriesUnit(point: SeriesPoint, kind: MetricKind, seriesUnit: String?): SeriesPoint {
            val unit = GlucoseUnit.of(serverToken = seriesUnit)
            if (kind.unitFamily != UnitFamily.glucose || unit == null || unit == GlucoseUnit.mgdL) return point
            return point.copy(value = UnitPreferences.standard.copy(glucose = unit).displayValue(point.value, kind = kind))
        }

        fun median(of: List<Double>): Double? {
            if (of.isEmpty()) return null
            val sorted = of.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
        }
    }
}

private val Measurement.asLatestSeriesPoint: SeriesPoint
    get() = SeriesPoint(
        id = id, at = recordedAt, value = value.primaryComponent, secondary = (value as? MeasurementValue.BloodPressure)?.diastolic,
    )

// omitted: preLoadHook, liveTodayStepCount, replacingTodayValue: the steps the phone counted, with the sync package
// omitted: rangeAccessibilityLabel: stands on ChartDetailRange

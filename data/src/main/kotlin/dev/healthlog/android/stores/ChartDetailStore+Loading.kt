package dev.healthlog.android.stores

import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.derive
import dev.healthlog.android.models.isDisplayableLatest
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LTTB
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.SeriesDayStats
import dev.healthlog.android.util.SeriesDownsampler
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/** Series, readings and comparison. A newer load takes the place of this one. */
suspend fun ChartDetailStore.load() {
    val generation = supersedeLoad()
    val currentRange = range
    val task = Task {
        isLoading = true
        error = null
        try {
            runFanOut(currentRange)
        } finally {
            if (loadGeneration == generation) isLoading = false
        }
    }
    loadTask = task
    task.join()
}

private suspend fun ChartDetailStore.runFanOut(currentRange: ChartDetailRange) {
    if (dataState is MetricDataState.Unknown) dataState = MetricDataState.Loading
    try {
        if (kind == MetricKind.bmi) {
            runBMIFanOut(currentRange)
            return
        }
        val startedAt = HLClock.now()
        val seriesDays = currentRange.rawValue.takeIf { ChartDetailStore.kindSupportsSeries(kind) }
        // The page of readings does not wait for the series, and a failure of one is not the other's.
        supervisorScope {
            val seriesAsync = if (ChartDetailStore.kindSupportsSeries(kind)) {
                async { measurementsRepo.series(kind, days = currentRange.rawValue) }
            } else {
                null
            }
            val recentLimit = ChartDetailStore.recentLimit(`for` = currentRange)
            val recentAsync = async { measurementsRepo.recent(kind, limit = recentLimit) }
            // Both reads are on the wire; until they land the page shows what the last ones left on the phone.
            showStoredStateIfEmpty(range = currentRange, limit = recentLimit)
            val raw = seriesAsync?.await()
            // Without a network the cache answered: its age stands before its values do.
            noteAge(of = kind, seriesDays = seriesDays, pageLimit = null, startedAt = startedAt, settles = false)
            series = withContext(Dispatchers.Default) { ChartDetailStore.makeSeries(from = raw, rangeDays = currentRange.rawValue) }
            try {
                val recent = recentAsync.await()
                noteAge(of = kind, seriesDays = seriesDays, pageLimit = recentLimit, startedAt = startedAt, settles = false)
                applyRecentPage(recent, currentRange, recentLimit)
                noteAge(of = kind, seriesDays = seriesDays, pageLimit = recentLimit, startedAt = startedAt)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                if (keepsStoredState(after = failure)) {
                    HLLog.api.notice("ChartDetail: the page failed, the stored state stays")
                } else {
                    applyRecentPageFailure(failure)
                    noteAge(of = kind, seriesDays = seriesDays, pageLimit = null, startedAt = startedAt)
                }
            }
        }
        metricSummary = insightsRepo.summary(kind)
        rangeTrend = insightsRepo.rangeTrend(kind, windowDays = currentRange.rawValue)
            ?.let { ChartDetailStore.WindowTrend(currentRange.rawValue, it) }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        dropDenied(after = failure)
        error = failure.asHLError()
    } finally {
        // On every way out, or the page waits for ever.
        collapseDataStateOnLoadFailure()
    }
}

private fun ChartDetailStore.cutoff(currentRange: ChartDetailRange): Instant =
    HLClock.now().addingTimeInterval(-currentRange.rawValue * 86_400.0)

/** How many readings the page of a range asks for. */
internal fun ChartDetailStore.Companion.recentLimit(`for`: ChartDetailRange): Int = if (`for` == ChartDetailRange.all) 2000 else 400

internal fun ChartDetailStore.applyRecentPage(recent: List<Measurement>, currentRange: ChartDetailRange, limit: Int) {
    val cutoff = cutoff(currentRange)
    recentPageCapLimit = if (ChartDetailStore.recentPageIsCut(recent, limit, cutoff)) limit else null
    sourceCountsForRange = ChartDetailStore.computeSourceCounts(measurements = recent, since = cutoff)
    val ofSource = recent.filter { sourceFilter == null || it.source == sourceFilter }
    recentInRange = ofSource.filter { it.recordedAt >= cutoff }
    latestRawMeasurement = ofSource.filter { it.isDisplayableLatest }.latest
    latestRawIsInSeriesUnit = false
    dataState = MetricDataState.derive(allSamples = recent, inRange = recentInRange, sourceFilterApplied = sourceFilter != null)
}

/** The first of several equal ones, as `max(by:)` finds it. */
private val List<Measurement>.latest: Measurement?
    get() = maxByOrNull { it.recordedAt }

/** The points of a good series stand in for the readings. */
private fun ChartDetailStore.applyRecentPageFailure(failure: Exception) {
    HLLog.api.warning("recent(kind:) fetch failed")
    recentPageCapLimit = null
    sourceCountsForRange = emptyList()
    val points = series?.points.orEmpty()
    if (points.isEmpty()) {
        recentInRange = emptyList()
        latestRawMeasurement = null
        settleEmptyAfterFailedPage(failure)
        return
    }
    val synthetic = ChartDetailStore.measurementsFromSeriesPoints(points, kind)
    recentInRange = synthetic
    latestRawMeasurement = synthetic.filter { it.isDisplayableLatest }.latest
    latestRawIsInSeriesUnit = true
    dataState = MetricDataState.derive(allSamples = synthetic, inRange = synthetic, sourceFilterApplied = sourceFilter != null)
}

/** The body mass index has no series. It follows from the weight and the height. */
private suspend fun ChartDetailStore.runBMIFanOut(currentRange: ChartDetailRange) {
    val heightCm = heightCmProvider?.invoke()
    try {
        val weight = measurementsRepo.series(MetricKind.weight, days = currentRange.rawValue)
        noteAge(of = MetricKind.weight, seriesDays = currentRange.rawValue, pageLimit = null, startedAt = HLClock.now())
        if (heightCm == null || heightCm <= 0 || weight.points.isEmpty()) {
            series = null
            recentInRange = emptyList()
            latestRawMeasurement = null
            dataState = MetricDataState.Empty(EmptyReason.NoData)
            return
        }
        val heightM = heightCm / 100
        val bmiPoints = weight.points.map { it.copy(value = it.value / (heightM * heightM), secondary = null) }
        val raw = MeasurementSeries(kind = MetricKind.bmi, points = bmiPoints, stats = MetricChartMath.statsFor(bmiPoints))
        series = withContext(Dispatchers.Default) { ChartDetailStore.makeSeries(from = raw, rangeDays = currentRange.rawValue) }
        val synthetic = ChartDetailStore.measurementsFromSeriesPoints(bmiPoints, MetricKind.bmi)
        val cutoff = cutoff(currentRange)
        recentInRange = synthetic.filter { it.recordedAt >= cutoff }
        latestRawMeasurement = synthetic.latest
        sourceCountsForRange = emptyList()
        dataState = MetricDataState.derive(allSamples = synthetic, inRange = recentInRange, sourceFilterApplied = false)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        HLLog.api.warning("ChartDetail: BMI weight-series fetch failed")
        latestRawMeasurement = null
        dropDenied(after = failure)
        recordLoadFailure(failure)
    }
}

private fun ChartDetailStore.collapseDataStateOnLoadFailure() {
    if (dataState !is MetricDataState.Unknown && dataState !is MetricDataState.Loading) return
    recentInRange = emptyList()
    dataState = MetricDataState.Empty(EmptyReason.NoData)
}

fun ChartDetailStore.Companion.measurementsFromSeriesPoints(points: List<SeriesPoint>, kind: MetricKind): List<Measurement> =
    points.map { point ->
        val secondary = point.secondary
        Measurement(
            id = point.id,
            kind = kind,
            recordedAt = point.at,
            value = if (secondary != null) MeasurementValue.BloodPressure(point.value, secondary) else MeasurementValue.Scalar(point.value),
            source = MeasurementSource.manual,
        )
    }

/** Fewer points for the chart, the figures from all of them. */
internal fun ChartDetailStore.Companion.makeSeries(
    from: MeasurementSeries?,
    rangeDays: Int,
    dayZone: ZoneId = ProfileTimeZoneBox.shared.current,
): MeasurementSeries? {
    val raw = from ?: return null
    val plotted = LTTB.downsampleSeries(SeriesDownsampler.downsampleIfNeeded(raw.points, rangeDays = rangeDays))
    return raw.replacing(points = plotted, dayStats = SeriesDayStats(raw.points, timeZone = dayZone, perPoint = raw.kind == MetricKind.sleep))
}

/** The kinds the series route of the server knows. */
fun ChartDetailStore.Companion.kindSupportsSeries(kind: MetricKind): Boolean = when (kind) {
    MetricKind.weight, MetricKind.bloodPressure, MetricKind.pulse, MetricKind.glucose, MetricKind.bodyFat, MetricKind.spo2,
    MetricKind.bodyWater, MetricKind.boneMass, MetricKind.sleep, MetricKind.steps, MetricKind.restingHeartRate, MetricKind.hrv,
    MetricKind.vo2Max,
    -> true
    else -> false
}

/** The most readings first. */
fun ChartDetailStore.Companion.computeSourceCounts(measurements: List<Measurement>, since: Instant): List<ChartDetailStore.SourceCount> =
    measurements.filter { it.recordedAt >= since }.groupBy { it.source }
        .map { (source, items) -> ChartDetailStore.SourceCount(source, items.size, items.maxOf { it.recordedAt }) }
        .sortedWith(compareBy({ -it.count }, { it.source.rawValue }))

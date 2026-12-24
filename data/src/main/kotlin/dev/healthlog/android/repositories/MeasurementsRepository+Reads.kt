package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MeasurementRecentLimits
import dev.healthlog.android.cache.MeasurementSeriesWindows
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementAggregator
import dev.healthlog.android.models.MeasurementAvailabilityDTO
import dev.healthlog.android.models.MeasurementListWireResponse
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.isCumulative
import dev.healthlog.android.models.onDeviceDays
import dev.healthlog.android.models.prefersSeriesForRecent
import dev.healthlog.android.models.wire
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

suspend fun MeasurementsRepository.recent(limit: Int = 50): List<Measurement> =
    listCache(limit)?.fetchCachingFirst(CacheKey.MeasurementsRecent(limit)) { fetchRecentDirect(limit) } ?: fetchRecentDirect(limit)

/** Only a length a write clears again is stored, see [MeasurementRecentLimits]. */
internal fun MeasurementsRepository.listCache(limit: Int): SWRCoordinator? = swr?.takeIf { MeasurementRecentLimits.isCached(limit) }

/** Only a length a write clears again is stored, see [MeasurementRecentLimits]. */
internal fun MeasurementsRepository.listCache(limit: Int): SWRCoordinator? = swr?.takeIf { MeasurementRecentLimits.isCached(limit) }

internal suspend fun MeasurementsRepository.fetchRecentDirect(limit: Int): List<Measurement> {
    val response = api.send(APIRequest.get<MeasurementListWireResponse>("/api/measurements", query = listOf("limit" to "$limit")))
    return MeasurementAggregator.mergeBloodPressure(response.measurements)
}

/** The newest readings of one kind. Blood pressure is two rows on the wire and one here. */
suspend fun MeasurementsRepository.recent(kind: MetricKind, limit: Int = 400): List<Measurement> {
    if (kind.prefersSeriesForRecent) return recentCumulative(kind, limit)
    if (kind == MetricKind.bloodPressure) return recentBloodPressurePairScoped(limit)
    val typeKey = kind.availabilitySummaryKey
    // A kind that adds up over the day is asked for by day: the server sums it.
    if (typeKey != null) return recentKindScoped(typeKey, kind, limit, groupByDay = kind.isCumulative)
    return recent(limit).filter { it.kind == kind }
}

internal suspend fun MeasurementsRepository.recentKindScoped(
    typeKey: String,
    kind: MetricKind,
    limit: Int,
    groupByDay: Boolean = false,
    sourceEq: MeasurementSource? = null,
): List<Measurement> {
    val fetch: suspend () -> List<Measurement> = {
        val query = mutableListOf("limit" to "$limit", "type" to typeKey)
        if (groupByDay) query += "groupBy" to "day"
        // The server knows no source called "unknown" and would refuse the request.
        if (sourceEq != null && sourceEq != MeasurementSource.unknown) query += "sourceEq" to sourceEq.wire.rawValue
        MeasurementAggregator.mergeBloodPressure(MeasurementsRepository.fetchListRows(api, query, limit))
    }
    var cacheType = if (groupByDay) "$typeKey:day" else typeKey
    if (sourceEq != null) cacheType += ":src:${sourceEq.wire.rawValue}"
    val rows = try {
        listCache(limit)?.fetchCachingFirst(CacheKey.MeasurementsRecentKind(cacheType, limit), fetch = fetch) ?: fetch()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        // An older server that does not know the filter must not leave the page empty.
        recent(limit)
    }
    return rows.filter { it.kind == kind && (sourceEq == null || it.source == sourceEq) }
}

suspend fun MeasurementsRepository.recentAll(limit: Int = 400): List<Measurement> = recent(limit)

/** [forceRevalidate] asks the server although a fresh answer is stored. */
suspend fun MeasurementsRepository.series(kind: MetricKind, days: Int, forceRevalidate: Boolean = false): MeasurementSeries =
    storedSeries(kind, days, forceRevalidate).onDeviceDays(account = ProfileTimeZoneBox.shared.current, device = HLClock.zone())

private suspend fun MeasurementsRepository.storedSeries(kind: MetricKind, days: Int, forceRevalidate: Boolean): MeasurementSeries {
    val cappedDays = MeasurementsRepository.clampDays(days)
    val swr = swr
    // A window no write would clear is not stored.
    if (swr == null || !MeasurementSeriesWindows.isCached(cappedDays)) return fetchSeriesDirect(kind, cappedDays)
    return swr.fetchCachingFirst(CacheKey.MeasurementSeries(kind, cappedDays), forceRevalidate) { fetchSeriesDirect(kind, cappedDays) }
}

private suspend fun MeasurementsRepository.fetchSeriesDirect(kind: MetricKind, days: Int): MeasurementSeries =
    seriesBatcher.series(wireKind = kind.seriesKindKey, days = days)

/** The kinds with at least one reading, ever. */
suspend fun MeasurementsRepository.availableKinds(): Set<MetricKind> = MeasurementsRepository.kinds(withDataIn = availabilitySummaries())

/** The server's mean of the last 30 days. */
suspend fun MeasurementsRepository.average30(`for`: MetricKind): Double? = tryOrNull { average30Read(`for`) }

/** Null means that there is none. A failed reading throws. */
suspend fun MeasurementsRepository.average30Read(`for`: MetricKind): Double? {
    val key = `for`.availabilitySummaryKey ?: return null
    return availabilitySummaries().summaries[key]?.avg30?.takeIf { it.isFinite() }
}

private suspend fun MeasurementsRepository.availabilitySummaries(): MeasurementAvailabilityDTO =
    swr?.fetchCachingFirst(CacheKey.MeasurementAvailability) { fetchAvailabilityDirect() } ?: fetchAvailabilityDirect()

private suspend fun MeasurementsRepository.fetchAvailabilityDirect(): MeasurementAvailabilityDTO =
    api.send(MeasurementAvailabilityDTO.request)

internal fun MeasurementsRepository.Companion.kinds(withDataIn: MeasurementAvailabilityDTO): Set<MetricKind> =
    MetricKind.entries.filter { kind -> (kind.availabilitySummaryKey?.let { withDataIn.summaries[it] }?.count ?: 0) > 0 }.toSet()

/** What the series route calls a kind. Not the name of the stored type. */
internal val MetricKind.seriesKindKey: String
    get() = when (this) {
        MetricKind.weight -> "weight"
        MetricKind.bloodPressure -> "bloodPressure"
        MetricKind.pulse -> "pulse"
        MetricKind.glucose -> "glucose"
        MetricKind.bodyFat -> "bodyFat"
        MetricKind.bodyTemperature -> "bodyTemperature"
        MetricKind.spo2 -> "oxygenSaturation"
        MetricKind.bodyWater -> "totalBodyWater"
        MetricKind.boneMass -> "boneMass"
        MetricKind.sleep -> "sleep"
        MetricKind.steps -> "steps"
        MetricKind.restingHeartRate -> "restingHeartRate"
        MetricKind.hrv -> "heartRateVariability"
        MetricKind.vo2Max -> "vo2Max"
        // The route has no other kind. The rest is here only so nothing is guessed: `kindSupportsSeries` keeps them away.
        else -> rawValue
    }

// omitted: state: nothing asks for one kind alone
// inlined: deriveState: MeasurementsRepository+TileFallback.kt

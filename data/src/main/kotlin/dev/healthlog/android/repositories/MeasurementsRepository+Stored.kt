package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.Cached
import dev.healthlog.android.cache.MeasurementRecentLimits
import dev.healthlog.android.cache.MeasurementSeriesWindows
import dev.healthlog.android.cache.writtenAt
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.isCumulative
import dev.healthlog.android.models.prefersSeriesForRecent
import java.time.Instant

// The rows the last read of a metric left on the device, with the moment they
// were written, and nothing asked of the server. The page of a metric draws them
// while its own read is on the wire.
//
// Null without a row. The rows belong to the account that is signed in: every
// sign-out and switch empties the cache, and a read that crosses one comes back
// null, see `SWRCoordinator.peek`.

/** The stored answer of [series]. */
suspend fun MeasurementsRepository.storedSeries(kind: MetricKind, days: Int): Cached<MeasurementSeries>? {
    val window = MeasurementsRepository.clampDays(days)
    if (!MeasurementSeriesWindows.isCached(window)) return null
    return swr?.peek<MeasurementSeries>(CacheKey.MeasurementSeries(kind = kind, days = window))
}

/** The stored answer of [recent], by the same way. Null for steps: their page is made from a series, there is no row of it. */
suspend fun MeasurementsRepository.storedRecent(kind: MetricKind, limit: Int): Cached<List<Measurement>>? {
    if (kind.prefersSeriesForRecent || !MeasurementRecentLimits.isCached(limit)) return null
    val type = MeasurementsRepository.pageType(of = kind) ?: return null
    val stored = swr?.peek<List<Measurement>>(CacheKey.MeasurementsRecentKind(type = type, limit = limit)) ?: return null
    return Cached(stored.value.filter { it.kind == kind }, stored.updatedAt)
}

/**
 * When the older of the rows a page was answered from was written: the series
 * over [seriesDays] and the page of [pageLimit] readings, each null where the
 * page has none. The page falls back to the page of all kinds, as [recent] does
 * when the one of the kind fails.
 */
suspend fun MeasurementsRepository.oldestRow(kind: MetricKind, seriesDays: Int?, pageLimit: Int?): Instant? {
    val swr = swr ?: return null
    val written = buildList {
        if (seriesDays != null) add(swr.writtenAt(CacheKey.MeasurementSeries(kind = kind, days = MeasurementsRepository.clampDays(seriesDays))))
        if (pageLimit != null && !kind.prefersSeriesForRecent) {
            val row = MeasurementsRepository.pageType(of = kind)?.let { swr.writtenAt(CacheKey.MeasurementsRecentKind(type = it, limit = pageLimit)) }
            add(row ?: swr.writtenAt(CacheKey.MeasurementsRecent(limit = pageLimit)))
        }
    }
    return written.filterNotNull().minOrNull()
}

/** The type [recent] stores the page of [of] under. */
private fun MeasurementsRepository.Companion.pageType(of: MetricKind): String? {
    val typeKey = of.availabilitySummaryKey ?: return null
    if (of.isCumulative) return "$typeKey:day"
    return if (of == MetricKind.bloodPressure) MeasurementRecentLimits.bloodPressurePairType else typeKey
}

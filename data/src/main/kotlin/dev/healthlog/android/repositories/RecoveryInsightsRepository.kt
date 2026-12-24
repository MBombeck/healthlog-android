package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.HRVMeasureRule
import dev.healthlog.android.models.MeasurementAvailabilityDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RecoveryInsightsDTO
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.services.APIClientProtocol

/** The recovery out of the summaries of all types, the same answer the list of measurements reads. */
class RecoveryInsightsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** Null where the server gives no summaries. */
    suspend fun fetch(forceRevalidate: Boolean = false): RecoveryInsightsDTO? {
        suspend fun networkFetch() = api.send(MeasurementAvailabilityDTO.request)
        val slice = absentOn(403, 404, 422) {
            swr?.fetchCachingFirst(CacheKey.MeasurementAvailability, forceRevalidate) { networkFetch() } ?: networkFetch()
        } ?: return null
        return buildFamily(slice)
    }

    suspend fun invalidateCache() {
        swr?.invalidate(listOf(CacheKey.MeasurementAvailability))
    }

    companion object {
        val familyOrder: List<MetricKind>
            get() = RecoveryInsightsDTO.familyOrder

        /** A type belongs to it with a newest reading and a mean of the last 30 days. Both go through as they are. */
        fun buildFamily(from: MeasurementAvailabilityDTO): RecoveryInsightsDTO = RecoveryInsightsDTO(
            items = familyOrder.mapNotNull { kind ->
                val key = kind.availabilitySummaryKey ?: return@mapNotNull null
                val stat = from.summaries[key]
                val latest = stat?.latest?.takeIf { it.isFinite() } ?: return@mapNotNull null
                val average = stat.avg30?.takeIf { it.isFinite() } ?: return@mapNotNull null
                RecoveryInsightsDTO.Item(id = key, latest = latest, average30 = average)
            },
            emptyReason = from.recoveryEmpty,
            hrvMeasuresWithReadings = HRVMeasureRule.measures(from.summaries),
            serverHRVMeasure = from.hrvMeasure,
            serverReportsHRVMeasure = from.reportsHRVMeasure,
        )
    }
}



// omitted: RecoverySummariesEnvelope, count, hrvShowsRMSSD, mean, unreportedReason, /api/analytics: iOS 1.7.3 reads /api/measurements/availability instead

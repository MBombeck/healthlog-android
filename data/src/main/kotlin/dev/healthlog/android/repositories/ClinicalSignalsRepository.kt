package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.InsightsBreathingScreeningDTO
import dev.healthlog.android.models.InsightsHealthStatusDTO
import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer

/** Three hints beside the pages. Each comes, or its card is not there. */
class ClinicalSignalsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    suspend fun fetchHealthStatus(): InsightsHealthStatusDTO? =
        fetch("/api/insights/health-status", CacheKey.InsightsHealthStatus(cacheDay()), serializer())

    suspend fun fetchBreathingScreening(): InsightsBreathingScreeningDTO? =
        fetch("/api/insights/breathing-screening", CacheKey.InsightsBreathingScreening(cacheDay()), serializer())

    suspend fun fetchLabsChanges(): InsightsLabsChangesDTO? =
        fetch("/api/insights/labs-changes", CacheKey.InsightsLabsChanges(cacheDay()), serializer())

    suspend fun invalidateCache() {
        val day = cacheDay()
        swr?.invalidate(listOf(CacheKey.InsightsHealthStatus(day), CacheKey.InsightsBreathingScreening(day), CacheKey.InsightsLabsChanges(day)))
    }

    private suspend fun <T : Any> fetch(path: String, key: CacheKey, serializer: KSerializer<T>): T? {
        suspend fun networkFetch(): T = api.send(APIRequest(serializer, HTTPMethod.get, path))
        return tryOrNull { swr?.fetchCachingFirst(key, serializer) { networkFetch() } ?: networkFetch() }
    }
}

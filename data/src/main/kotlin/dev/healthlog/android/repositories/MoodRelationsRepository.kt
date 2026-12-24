package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.MoodRelationsResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** `GET /api/mood/insights`. An actor in Swift; it holds nothing that changes. */
class MoodRelationsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    suspend fun fetch(): MoodRelationsResponse {
        suspend fun networkFetch() = api.send(APIRequest.get<MoodRelationsResponse>("/api/mood/insights"))
        return swr?.fetchCachingFirst(CacheKey.MoodInsights) { networkFetch() } ?: networkFetch()
    }

    /** The same, its stability and its patterns cut to [days]. */
    suspend fun stability(days: Int): MoodRelationsResponse {
        if (days == defaultWindowDays) return fetch()
        suspend fun networkFetch() = api.send(APIRequest.get<MoodRelationsResponse>("/api/mood/insights", query = listOf("days" to "$days")))
        return swr?.fetchCachingFirst(CacheKey.MoodInsightsWindow(days)) { networkFetch() } ?: networkFetch()
    }

    suspend fun invalidateCache() {
        swr?.invalidate(listOf(CacheKey.MoodInsights) + listOf(30, 90, 180, 365).map { CacheKey.MoodInsightsWindow(days = it) })
    }

    companion object {
        /** What the server takes without a number. */
        const val defaultWindowDays = 365
    }
}

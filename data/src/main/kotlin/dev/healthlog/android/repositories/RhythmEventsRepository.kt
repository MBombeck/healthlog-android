package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

class RhythmEventsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** Null on a server without the route. An empty list is an answer. */
    suspend fun fetch(): RhythmEventsDTO? {
        suspend fun networkFetch(): RhythmEventsDTO {
            val page = api.listPage(APIRequest.get<RhythmEventsDTO>("/api/insights/rhythm-events"))
            // The newest 200, and no way to ask for more.
            if (page.cap?.truncated == true) CappedListReader.logCut("/api/insights/rhythm-events")
            return page.data
        }
        return absentOn(404, 422) { swr?.fetchCachingFirst(CacheKey.RhythmEvents(cacheDay())) { networkFetch() } ?: networkFetch() }
    }
}

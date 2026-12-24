package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.NarrativeDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

class NarrativeRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** Null where nobody writes a review, and for one that cannot be read: a card less, no error on the page. */
    suspend fun fetch(period: NarrativeDTO.Period, locale: String, bypassCache: Boolean = false): NarrativeDTO? {
        suspend fun networkFetch() =
            api.send(APIRequest.get<NarrativeDTO>("/api/insights/narrative", query = listOf("period" to period.rawValue, "locale" to locale)))
        val swr = swr.takeIf { !bypassCache }
        val key = CacheKey.InsightsNarrative(period = period.rawValue, locale = locale, day = cacheDay())
        return try {
            absentOn(403, 404, 422) { swr?.fetchCachingFirst(key) { networkFetch() } ?: networkFetch() }
        } catch (_: HLError.AiUnavailable) {
            null
        } catch (_: HLError.Decoding) {
            null
        }
    }
}

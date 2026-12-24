package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.CorrelationDiscoveryResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.errorCode
import dev.healthlog.android.util.HLError

class CorrelationsDiscoveryRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** Null where the server has no such page or the operator switched it off: then the block is not there. */
    suspend fun fetch(): CorrelationDiscoveryResponse? {
        suspend fun networkFetch() = api.send(APIRequest.get<CorrelationDiscoveryResponse>("/api/insights/correlations"))
        return try {
            swr?.fetchCachingFirst(CacheKey.Correlations) { networkFetch() } ?: networkFetch()
        } catch (error: HLError.Server) {
            val hidden = error.status == 404 || error.status == 422 ||
                (error.status == 403 && error.code?.startsWith("assistant.disabled") == true)
            if (hidden) null else throw error
        } catch (error: HLError.AiUnavailable) {
            if (error.refusal.errorCode.startsWith(AIRefusal.operatorDisabledPrefix)) null else throw error
        }
    }

    suspend fun invalidateCache() {
        swr?.invalidate(listOf(CacheKey.Correlations))
    }
}

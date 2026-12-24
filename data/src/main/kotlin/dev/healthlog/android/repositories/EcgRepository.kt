package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.EcgDetailDTO
import dev.healthlog.android.models.EcgListDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** The recordings of the heart. The list lies in the store for a day, a curve never does. */
class EcgRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** Null where the area is off: then there is no page. */
    suspend fun fetchList(): EcgListDTO? {
        suspend fun networkFetch(): EcgListDTO {
            val page = api.listPage(APIRequest.get<EcgListDTO>(listPath))
            // The newest 200, and no way to ask for more.
            if (page.cap?.truncated == true) CappedListReader.logCut(listPath)
            return page.data
        }
        return absentOn(403, 404, 422) { swr?.fetchCachingFirst(CacheKey.InsightsEcg(cacheDay())) { networkFetch() } ?: networkFetch() }
    }

    suspend fun fetchDetail(id: String): EcgDetailDTO? =
        absentOn(403, 404, 422) { api.send(APIRequest.get<EcgDetailDTO>("$listPath/$id")) }

    suspend fun invalidateCache() {
        swr?.invalidate(listOf(CacheKey.InsightsEcg(cacheDay())))
    }

    private companion object {
        const val listPath = "/api/insights/ecg"
    }
}

// omitted: EcgUploadAuthenticationLease, ValidationError, staleAuthentication, ownerUserID, authorizationHeader, isCurrent, validate: sends recordings of Apple Health
// omitted: uploadRecording, deleteAppleHealthRecordings: sends recordings of Apple Health

package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.VisitList
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError

/** The visits, only read. Kept, so the page opens without a network. Asked for when it opens and not before. */
class VisitsRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /** [forceRevalidate] asks past a fresh row, but not past the stored one without a network. */
    suspend fun list(forceRevalidate: Boolean = false): VisitList {
        suspend fun fetch(): VisitList = api.send(APIRequest.get<VisitList>(path))
        return swr?.fetchCachingFirst(CacheKey.Visits, forceRevalidate = forceRevalidate) { fetch() } ?: fetch()
    }

    companion object {
        const val path = "/api/encounters"

        /** An older server, or a record whose visits are not shared. There is nothing to show then, and nothing went wrong. */
        fun isRouteMissing(error: Throwable): Boolean =
            error is HLError.ModuleDisabled || error is HLError.Server && (error.status == 404 || error.status == 403)
    }
}

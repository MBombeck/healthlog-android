package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The target ranges of every metric in one answer. */
class InsightsTargetsRepository(
    private val api: APIClientProtocol,
    /** Seconds. */
    private val cacheTTL: Double = 60.0,
    private val clock: () -> Instant = { HLClock.now() },
    private val swr: SWRCoordinator? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val isolation = dispatcher.limitedParallelism(1)
    private var cached: InsightsTargetsResponseDTO? = null
    private var cachedAt: Instant? = null

    /** A failed request answers with the last one, when there is any. */
    suspend fun fetch(): InsightsTargetsResponseDTO = withContext(isolation) {
        val held = cached
        val at = cachedAt
        if (held != null && at != null && clock().timeIntervalSince(at) < cacheTTL) return@withContext held
        suspend fun networkFetch() = api.send(APIRequest.get<InsightsTargetsResponseDTO>("/api/insights/targets"))
        try {
            val payload = swr?.fetchCachingFirst(CacheKey.InsightsTargets) { networkFetch() } ?: networkFetch()
            cached = payload
            cachedAt = clock()
            payload
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.warning("InsightsTargetsRepository.fetch failed")
            cached ?: throw error
        }
    }

    suspend fun invalidateCache() = withContext(isolation) {
        cached = null
        cachedAt = null
    }
}

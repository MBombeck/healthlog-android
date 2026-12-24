package dev.healthlog.android.repositories

import dev.healthlog.android.models.SourcePriorityDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** Asked at most every five minutes; an old answer beats none. */
class SourcePriorityRepository(private val api: APIClientProtocol, private val cacheTTL: Double = 300.0, private val clock: () -> Instant = HLClock::now) {
    private var cached: SourcePriorityDTO? = null
    private var cachedAt: Instant? = null

    suspend fun fetch(): SourcePriorityDTO {
        cached?.let { known -> if (cachedAt?.let { clock().timeIntervalSince(it) < cacheTTL } == true) return known }
        return try {
            api.send(APIRequest.get<SourcePriorityDTO>("/api/auth/me/source-priority")).also(::remember)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val stale = cached ?: throw error
            HLLog.api.warning("SourcePriorityRepository.fetch failed; returning stale cache")
            stale
        }
    }

    suspend fun update(payload: SourcePriorityDTO): SourcePriorityDTO =
        api.send(APIRequest.put<SourcePriorityDTO, _>("/api/auth/me/source-priority", payload)).also(::remember)

    private fun remember(payload: SourcePriorityDTO) {
        cached = payload
        cachedAt = clock()
    }

    fun invalidateCache() {
        cached = null
        cachedAt = null
    }
}

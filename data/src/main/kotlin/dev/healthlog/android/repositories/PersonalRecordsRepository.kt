package dev.healthlog.android.repositories

import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/** `GET /api/personal-records`. An answer holds for five minutes, and without a network for as long as the app runs. */
class PersonalRecordsRepository(
    private val api: APIClientProtocol,
    /** Seconds. */
    private val cacheTTL: Double = 300.0,
    private val clock: () -> Instant = { HLClock.now() },
) {
    private data class CachedEntry(val payload: List<PersonalRecordDTO>, val cachedAt: Instant)

    private val cache = ConcurrentHashMap<String, CachedEntry>()

    suspend fun list(metricType: String? = null, limit: Int = 100): List<PersonalRecordDTO> {
        val key = "${metricType ?: "*"}|$limit"
        cache[key]?.let { if (clock().timeIntervalSince(it.cachedAt) < cacheTTL) return it.payload }
        try {
            val query = listOfNotNull("limit" to "$limit", metricType?.let { "metricType" to it })
            // A list that was cut is asked for once more, as long as the server gives it.
            val payload = CappedListReader.readUpToCeiling<List<PersonalRecordDTO>>(
                api = api, path = "/api/personal-records", query = query, limit = limit, ceiling = CappedListReader.personalRecordsCeiling,
            )
            cache[key] = CachedEntry(payload, cachedAt = clock())
            return payload
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val stale = cache[key]?.payload ?: throw error
            HLLog.api.warning("PersonalRecordsRepository.list fetch failed, returning stale cache")
            return stale
        }
    }

    fun invalidateCache() = cache.clear()
}

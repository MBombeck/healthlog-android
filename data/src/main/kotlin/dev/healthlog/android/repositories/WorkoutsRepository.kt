package dev.healthlog.android.repositories

import dev.healthlog.android.models.ActivityCalendarSummary
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.models.WorkoutListResponseDTO
import dev.healthlog.android.models.WorkoutsListLayoutPut
import dev.healthlog.android.models.WorkoutsListLayoutResponse
import dev.healthlog.android.models.WorkoutsSummaryLayout
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.iso8601Fractional
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/**
 * The workouts, a page at a time, and one of them. What was read stays usable
 * for [cacheTTL] seconds and stands in for a read that failed. A new first page
 * throws the later pages of the same filter away: a workout that moved from one
 * to the other would be lost or shown twice. An actor in Swift.
 */
class WorkoutsRepository(
    private val api: APIClientProtocol,
    /** Seconds. */
    private val cacheTTL: Double = 60.0,
    private val clock: () -> Instant = { HLClock.now() },
) {
    private class CachedList(
        val payload: WorkoutListResponseDTO,
        val cachedAt: Instant,
        /** The question without the page. */
        val filter: String,
    )

    private class CachedDetail(val payload: WorkoutListEntryDTO, val cachedAt: Instant)

    private val listCache = ConcurrentHashMap<String, CachedList>()
    private val detailCache = ConcurrentHashMap<String, CachedDetail>()

    /** 200 at most. [bypassFreshCache] asks even when the last answer is fresh. */
    suspend fun list(
        limit: Int = 50,
        offset: Int = 0,
        since: Instant? = null,
        until: Instant? = null,
        sportType: String? = null,
        bypassFreshCache: Boolean = false,
    ): WorkoutListResponseDTO {
        val filter = filterKey(since = since, until = until, sportType = sportType)
        val key = "$limit|$offset|$filter"
        if (!bypassFreshCache) listCache[key]?.takeIf { isFresh(it.cachedAt) }?.let { return it.payload }
        return orStale({ listCache[key]?.payload }) {
            val query = buildList {
                add("limit" to "$limit")
                add("offset" to "$offset")
                since?.let { add("since" to iso8601Fractional(it)) }
                until?.let { add("until" to iso8601Fractional(it)) }
                sportType?.let { add("sportType" to it) }
            }
            val payload = api.send(APIRequest.get<WorkoutListResponseDTO>("/api/workouts", query = query))
            if (offset == 0) listCache.values.removeIf { it.filter == filter }
            listCache[key] = CachedList(payload, cachedAt = clock(), filter = filter)
            payload
        }
    }

    suspend fun workout(id: String): WorkoutListEntryDTO {
        detailCache[id]?.takeIf { isFresh(it.cachedAt) }?.let { return it.payload }
        return orStale({ detailCache[id]?.payload }) {
            api.send(APIRequest.get<WorkoutListEntryDTO>("/api/workouts/$id")).also { detailCache[id] = CachedDetail(it, cachedAt = clock()) }
        }
    }

    private fun isFresh(cachedAt: Instant): Boolean = clock().timeIntervalSince(cachedAt) < cacheTTL

    private suspend fun <T> orStale(stale: () -> T?, read: suspend () -> T): T = try {
        read()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        val held = stale() ?: throw error
        HLLog.api.warning("WorkoutsRepository fetch failed; returning what is held: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
        held
    }

    // MARK: - Summary

    /** The figures of this month. */
    suspend fun activityMonthSummary(): ActivityCalendarSummary =
        api.send(APIRequest.get<ActivityCalendarSummary>("/api/activity/calendar", query = listOf("period" to "month")))

    /** Null when the server does not know the list. */
    suspend fun workoutsSummaryLayout(): WorkoutsSummaryLayout? = try {
        api.send(APIRequest.get<WorkoutsListLayoutResponse>(layoutPath)).workouts
    } catch (error: HLError.Server) {
        if (!error.hasNoRoute && !error.refuses(400)) throw error
        null
    }

    /** Answers with what the server made of it. */
    suspend fun saveWorkoutsSummaryLayout(body: WorkoutsListLayoutPut): WorkoutsSummaryLayout? =
        api.send(APIRequest.put<WorkoutsListLayoutResponse, _>(layoutPath, body)).workouts

    /**
     * From 1.51 on of any source, and the server remembers it, so the next sync
     * does not bring it back. An older one refuses a synced workout. One that is
     * gone already counts as deleted.
     */
    suspend fun deleteWorkout(id: String) {
        try {
            api.sendVoid(APIRequest.delete<EmptyPayload>("/api/workouts/$id"))
        } catch (error: HLError.Server) {
            if (!error.refuses(404)) throw error
        }
        listCache.clear()
        detailCache.remove(id)
    }

    /** Every account begins without the answers of the one before. */
    fun invalidateCache() {
        listCache.clear()
        detailCache.clear()
    }

    companion object {
        private const val layoutPath = "/api/settings/module-list-layout"

        fun isSyncedSourceRefusal(error: Throwable): Boolean =
            error is HLError.Server && error.status == 409 && error.code == "workout.delete.synced_source"

        private fun filterKey(since: Instant?, until: Instant?, sportType: String?): String =
            "${since?.let(::iso8601Fractional) ?: ""}|${until?.let(::iso8601Fractional) ?: ""}|${sportType ?: ""}"
    }
}

// omitted: WorkoutBatchUploading, uploadBatch, replayUploadBatch, postBatch, sendBatch, enqueue, deleteAppleHealthWorkouts, encoder, outbox, routeUploadAllowed: a batch of the health store holds on to one session (AuthLease) and comes with the sync module, which has WorkoutIngestDTO and WorkoutRouteOptIn ready
// inlined: cacheKey: stands in `list`

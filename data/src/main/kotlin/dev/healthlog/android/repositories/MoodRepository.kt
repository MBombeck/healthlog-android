package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.MeasurementListResponse
import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.Serializable

/** What became of one check-in. */
sealed interface MoodWriteOutcome {
    data class Accepted(val entry: MoodEntry) : MoodWriteOutcome

    /** Not on the server yet, and safe in the outbox. */
    data class Queued(val entry: MoodEntry, val transport: HLError) : MoodWriteOutcome

    /** Neither there nor here. Never to be shown as saved. */
    data class EnqueueLost(val error: HLError) : MoodWriteOutcome

    data class Rejected(val error: HLError) : MoodWriteOutcome

    val isDurable: Boolean
        get() = this is Accepted || this is Queued
}

/** The check-ins on the server. Writes go through the outbox. An actor in Swift. */
class MoodRepository(
    internal val api: APIClientProtocol,
    internal val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
    /** The days of a request are cut in the zone of the account. */
    private val profileTimeZone: () -> ZoneId = { ProfileDay.timeZone },
) {
    /** Every entry of the last [days] days, page by page. */
    suspend fun recent(days: Int = 365): List<MoodEntry> {
        val (from, to) = dayWindow(days, now = HLClock.now(), timeZone = profileTimeZone())
        suspend fun networkFetch(): List<MoodEntry> {
            val all = mutableListOf<MoodEntry>()
            repeat(maxPages) {
                val query = listOf("from" to from, "to" to to, "limit" to "$pageSize", "offset" to "${all.size}")
                val response = api.send(APIRequest.get<MoodListResponse>("/api/mood-entries", query = query))
                all += response.entries
                val total = response.meta?.total
                if (response.entries.size < pageSize || total != null && all.size >= total) return all
            }
            return all
        }
        return swr?.fetchCachingFirst(CacheKey.MoodEntries(days)) { networkFetch() } ?: networkFetch()
    }

    /** `GET /api/mood/analytics`: the mean of every day as the server counts it. */
    suspend fun dailySeries(forceRevalidate: Boolean = false): MoodAnalyticsEnrichment? {
        suspend fun networkFetch() = api.send(APIRequest.get<MoodAnalyticsEnrichment>("/api/mood/analytics"))
        return swr?.fetchCachingFirst(CacheKey.MoodDailySeries, forceRevalidate) { networkFetch() } ?: networkFetch()
    }

    /** One page of the history, past the cache: a filter is a new question. */
    suspend fun history(query: MoodHistoryQuery): MoodListResponse =
        api.send(APIRequest.get<MoodListResponse>("/api/mood-entries", query = query.queryItems))

    /** Throws whatever is not an answer of the server, also when the entry waits in the outbox. */
    suspend fun log(
        score: Int,
        tags: List<String>,
        tagKeys: List<String> = emptyList(),
        note: String?,
        recordedAt: Instant? = null,
        localID: String? = null,
    ): MoodEntry = when (val outcome = logDurable(score, tags, tagKeys, note, recordedAt, localID)) {
        is MoodWriteOutcome.Accepted -> outcome.entry
        is MoodWriteOutcome.Queued -> throw outcome.transport
        is MoodWriteOutcome.EnqueueLost -> throw outcome.error
        is MoodWriteOutcome.Rejected -> throw outcome.error
    }

    internal suspend fun logDurable(
        score: Int,
        tags: List<String>,
        tagKeys: List<String> = emptyList(),
        note: String?,
        recordedAt: Instant? = null,
        localID: String? = null,
    ): MoodWriteOutcome {
        val id = localID ?: "local-${UUID.randomUUID().toString().uppercase()}"
        val entry = MoodEntry(id = id, recordedAt = recordedAt ?: HLClock.now(), score = score, tags = tags, tagKeys = tagKeys, note = note)
        return logManual(entry, IdempotencyKey())
    }

    /** Stored before it is sent: an entry somebody made can be read again from nowhere else. */
    private suspend fun logManual(entry: MoodEntry, idempotencyKey: IdempotencyKey): MoodWriteOutcome = try {
        val op = OutboxQueue.Operation(
            kind = OutboxKind.logMood, payload = OutboxQueue.Payloads.encode(entry), idempotencyKey = idempotencyKey.raw, clientEntityId = entry.id,
        )
        val saved = outbox.writeAhead(op) { postEntry(entry, idempotencyKey) }
        // An edit or a delete that waited for this entry follows it to its new id.
        tryOrNull { outbox.applyEntityRemap(from = entry.id, to = saved.id) }
        MoodWriteOutcome.Accepted(saved)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: HLError) {
        when {
            error is HLError.NotPersisted -> MoodWriteOutcome.EnqueueLost(error)
            error.shouldPersistToOutbox -> MoodWriteOutcome.Queued(entry, transport = error)
            else -> MoodWriteOutcome.Rejected(error)
        }
    } catch (error: Exception) {
        MoodWriteOutcome.Rejected(HLError.Unknown(error.toString()))
    }

    suspend fun replay(entry: MoodEntry, idempotencyKey: String): MoodEntry = postEntry(entry, IdempotencyKey(idempotencyKey))

    suspend fun delete(id: String) {
        if (OutboxQueue.isProvisionalEntityID(id)) return deleteProvisional(id)
        val idempotencyKey = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMood(id))
        val op = OutboxQueue.Operation(kind = OutboxKind.deleteMood, payload = payload, idempotencyKey = idempotencyKey.raw)
        outbox.writeAhead(op) { deleteRequest(id, idempotencyKey) }
    }

    suspend fun replayDelete(id: String, idempotencyKey: String) = deleteRequest(id, IdempotencyKey(idempotencyKey))

    suspend fun update(id: String, patch: MoodEntryPatch): MoodEntry {
        if (OutboxQueue.isProvisionalEntityID(id)) return updateProvisional(id, patch)
        val idempotencyKey = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateMood(id, patch))
        val op = OutboxQueue.Operation(kind = OutboxKind.updateMood, payload = payload, idempotencyKey = idempotencyKey.raw)
        return outbox.writeAhead(op) { patchRequest(id, patch, idempotencyKey) }
    }

    suspend fun replayUpdate(id: String, patch: MoodEntryPatch, idempotencyKey: String): MoodEntry = patchRequest(id, patch, IdempotencyKey(idempotencyKey))

    /** What is stored about moods is old after a write. */
    internal suspend fun invalidateMoodCaches() {
        swr?.invalidate(MutationKind.MoodEntryChange.affectedKeys)
    }

    private suspend fun deleteRequest(id: String, idempotencyKey: IdempotencyKey) {
        api.send(APIRequest.delete<EmptyResponse>("/api/mood-entries/$id", idempotencyKey = idempotencyKey))
        swr?.dropEntries(listOf(id), from = MutationKind.MoodEntryChange.affectedKeys)
    }

    /** `PUT`: the route knows no `PATCH`. */
    private suspend fun patchRequest(id: String, patch: MoodEntryPatch, idempotencyKey: IdempotencyKey): MoodEntry =
        api.send(APIRequest.put<MoodEntry, _>("/api/mood-entries/$id", patch, idempotencyKey = idempotencyKey)).also { invalidateMoodCaches() }

    private suspend fun postEntry(entry: MoodEntry, idempotencyKey: IdempotencyKey): MoodEntry =
        api.send(APIRequest.post<MoodEntry, _>("/api/mood-entries", entry, idempotencyKey = idempotencyKey)).also { invalidateMoodCaches() }

    internal data class DayWindow(val from: String, val to: String)

    companion object {
        /** The server gives no more at once. */
        private const val pageSize = 500

        /** So a wrong total cannot make it ask forever. */
        private const val maxPages = 80

        internal fun dayWindow(days: Int, now: Instant, timeZone: ZoneId): DayWindow {
            val to = ProfileDay.key(now, timeZone)
            return DayWindow(from = ProfileDay.key(to, addingDays = -maxOf(days, 0)), to = to)
        }
    }
}

@Serializable
data class MoodListResponse(val entries: List<MoodEntry>, val meta: MeasurementListResponse.ListMeta? = null)

// omitted: localIdentifier, enqueueDurably, deleteAppleHealthEntries: entries read from the health data of the phone, with the sync module
// omitted: APPLE_HEALTH: entries read from the health data of the phone, with the sync module
// omitted: encoder: hlJson

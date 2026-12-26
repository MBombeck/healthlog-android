package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryPatch
import dev.healthlog.android.models.custommetrics.CustomMetricPatch
import dev.healthlog.android.models.custommetrics.ListCustomMetricEntriesResponse
import dev.healthlog.android.models.custommetrics.ListCustomMetricsResponse
import dev.healthlog.android.models.labs.DeletedFlagResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The metrics a person defines, and their values. No module switches them off.
 * The list is kept for reading without a network, the values of one metric are
 * not. Every write is in the outbox before it goes out. An actor in Swift.
 */
class CustomMetricsRepository(
    private val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
) {
    // MARK: - Reads

    suspend fun customMetrics(): ListCustomMetricsResponse = customMetricsAnswer().list

    /** [isFresh]: the server was asked for it now. A stored list, or one another reader had under way, may be older than the values the caller holds. */
    data class CustomMetricsAnswer(val list: ListCustomMetricsResponse, val isFresh: Boolean)

    suspend fun customMetricsAnswer(): CustomMetricsAnswer {
        val asked = AtomicBoolean(false)
        suspend fun networkFetch(): ListCustomMetricsResponse {
            asked.set(true)
            return api.send(APIRequest.get<ListCustomMetricsResponse>("/api/custom-metrics"))
        }
        val list = swr?.fetchCachingFirst(CacheKey.CustomMetrics) { networkFetch() } ?: networkFetch()
        return CustomMetricsAnswer(list, asked.get())
    }

    /** What is stored, however old. Asks nobody. */
    suspend fun cachedCustomMetrics(): ListCustomMetricsResponse? = swr?.peek<ListCustomMetricsResponse>(CacheKey.CustomMetrics)?.value

    /** Without its newest value and its count, which only the list has. */
    suspend fun customMetric(id: String): CustomMetricDTO = api.send(APIRequest.get<CustomMetricDTO>("/api/custom-metrics/$id"))

    suspend fun entries(metricID: String, limit: Int = 100, offset: Int = 0, sortDir: String = "desc"): ListCustomMetricEntriesResponse = api.send(
        APIRequest.get<ListCustomMetricEntriesResponse>(
            "/api/custom-metrics/$metricID/entries",
            query = listOf("limit" to "${limit.coerceIn(1, entriesPageCap)}", "offset" to "${maxOf(offset, 0)}", "sortDir" to sortDir),
        ),
    )

    // MARK: - Metric-definition writes

    /** A name that is in use answers 409. One that was deleted brings its metric back, history and all. */
    suspend fun createMetric(body: CustomMetricCreate, clientEntityId: String? = null): CustomMetricDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.createCustomMetric, CustomMetricOutboxPayloads.CreateCustomMetric(body), key, clientEntityId) {
            api.send(APIRequest.post<CustomMetricDTO, _>("/api/custom-metrics", body, idempotencyKey = key)).also { invalidate() }
        }
    }

    suspend fun replayCreateMetricReturningServerId(body: CustomMetricCreate, idempotencyKey: String): String =
        api.send(APIRequest.post<CustomMetricDTO, _>("/api/custom-metrics", body, idempotencyKey = IdempotencyKey(idempotencyKey))).id

    suspend fun updateMetric(id: String, patch: CustomMetricPatch): CustomMetricDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.updateCustomMetric, CustomMetricOutboxPayloads.UpdateCustomMetric(id, patch), key, clientEntityId = id) {
            api.send(APIRequest.patch<CustomMetricDTO, _>("/api/custom-metrics/$id", patch, idempotencyKey = key)).also { invalidate() }
        }
    }

    suspend fun replayUpdateMetric(id: String, patch: CustomMetricPatch, idempotencyKey: String) {
        api.send(APIRequest.patch<CustomMetricDTO, _>("/api/custom-metrics/$id", patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** The values stay on the server and come back with the name. */
    suspend fun deleteMetric(id: String) {
        val key = IdempotencyKey()
        writeAhead(OutboxKind.deleteCustomMetric, CustomMetricOutboxPayloads.DeleteCustomMetric(id), key, clientEntityId = id) {
            api.send(APIRequest.delete<DeletedFlagResponse>("/api/custom-metrics/$id", idempotencyKey = key))
            swr?.dropEntries(listOf(id), from = listOf(CacheKey.CustomMetrics))
        }
    }

    suspend fun replayDeleteMetric(id: String, idempotencyKey: String) {
        api.send(APIRequest.delete<DeletedFlagResponse>("/api/custom-metrics/$id", idempotencyKey = IdempotencyKey(idempotencyKey)))
        swr?.dropEntries(listOf(id), from = listOf(CacheKey.CustomMetrics))
    }

    // MARK: - Entry writes

    suspend fun createEntry(metricID: String, body: CustomMetricEntryCreate, clientEntryID: String? = null): CustomMetricEntryDTO {
        val key = IdempotencyKey()
        val payload = CustomMetricOutboxPayloads.CreateCustomMetricEntry(metricID, body, entryID = clientEntryID)
        return writeAhead(OutboxKind.createCustomMetricEntry, payload, key, clientEntityId = metricID) {
            api.send(APIRequest.post<CustomMetricEntryDTO, _>("/api/custom-metrics/$metricID/entries", body, idempotencyKey = key))
                .also { invalidate() }
        }
    }

    /** With the id the server gave, so what waits for the value finds it. */
    suspend fun replayCreateEntry(metricID: String, body: CustomMetricEntryCreate, idempotencyKey: String): String {
        val path = "/api/custom-metrics/$metricID/entries"
        return api.send(APIRequest.post<CustomMetricEntryDTO, _>(path, body, idempotencyKey = IdempotencyKey(idempotencyKey))).id
    }

    suspend fun updateEntry(metricID: String, entryID: String, patch: CustomMetricEntryPatch): CustomMetricEntryDTO {
        val key = IdempotencyKey()
        val payload = CustomMetricOutboxPayloads.UpdateCustomMetricEntry(metricID, entryID, patch)
        return writeAhead(OutboxKind.updateCustomMetricEntry, payload, key, clientEntityId = entryID) {
            api.send(APIRequest.patch<CustomMetricEntryDTO, _>("/api/custom-metrics/$metricID/entries/$entryID", patch, idempotencyKey = key))
                .also { invalidate() }
        }
    }

    suspend fun replayUpdateEntry(metricID: String, entryID: String, patch: CustomMetricEntryPatch, idempotencyKey: String) {
        val path = "/api/custom-metrics/$metricID/entries/$entryID"
        api.send(APIRequest.patch<CustomMetricEntryDTO, _>(path, patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** For good. The page asks first and offers no undo. */
    suspend fun deleteEntry(metricID: String, entryID: String) {
        val key = IdempotencyKey()
        val payload = CustomMetricOutboxPayloads.DeleteCustomMetricEntry(metricID, entryID)
        writeAhead(OutboxKind.deleteCustomMetricEntry, payload, key, clientEntityId = entryID) {
            api.send(APIRequest.delete<DeletedFlagResponse>("/api/custom-metrics/$metricID/entries/$entryID", idempotencyKey = key))
            forgetList()
        }
    }

    suspend fun replayDeleteEntry(metricID: String, entryID: String, idempotencyKey: String) {
        val path = "/api/custom-metrics/$metricID/entries/$entryID"
        api.send(APIRequest.delete<DeletedFlagResponse>(path, idempotencyKey = IdempotencyKey(idempotencyKey)))
        forgetList()
    }

    /** The list names the newest value and not its id. Nobody can say whether it was the deleted one, so the row goes. */
    private suspend fun forgetList() {
        swr?.remove(listOf(CacheKey.CustomMetrics))
    }

    /** A new value changes the list as well: it carries the newest and the count. */
    private suspend fun invalidate() {
        swr?.invalidate(listOf(CacheKey.CustomMetrics))
    }

    private suspend inline fun <reified Payload, Result> writeAhead(
        kind: OutboxKind,
        payload: Payload,
        key: IdempotencyKey,
        clientEntityId: String? = null,
        noinline send: suspend () -> Result,
    ): Result = outbox.writeAhead(
        OutboxQueue.Operation(
            kind = kind, payload = OutboxQueue.Payloads.encode(payload), idempotencyKey = key.raw, clientEntityId = clientEntityId,
        ),
        send = send,
    )

    companion object {
        /** The server takes no larger page. */
        const val entriesPageCap = 500

        fun isDuplicateName(error: Throwable): Boolean = (error as? HLError.Server)?.status == 409
    }
}

// omitted: encoder: hlJson writes every body

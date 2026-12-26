package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.records.DeleteRecordResult
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyHistoryEntryDTO
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError

/** The conditions in the family. An actor in Swift, without state here. */
class FamilyHistoryRepository(
    private val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
) {
    /** The newest first. */
    suspend fun list(limit: Int = 100): List<FamilyHistoryEntryDTO> {
        val query = listOf("limit" to limit.toString())
        suspend fun networkFetch(): List<FamilyHistoryEntryDTO> =
            CappedListReader.readUpToCeiling(api, "/api/family-history", query, limit = limit, ceiling = CappedListReader.familyHistoryCeiling)
        if (swr != null) return swr.fetchCachingFirst(CacheKey.FamilyHistory) { networkFetch() }
        return networkFetch()
    }

    suspend fun get(id: String): FamilyHistoryEntryDTO = api.send(APIRequest.get<FamilyHistoryEntryDTO>("/api/family-history/$id"))

    suspend fun create(body: FamilyHistoryCreate, clientEntityId: String? = null): FamilyHistoryEntryDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.createFamilyHistory, RecordsPayloads.CreateFamilyHistory(body), key, clientEntityId) {
            val created = api.send(APIRequest.post<FamilyHistoryEntryDTO, _>("/api/family-history", body, idempotencyKey = key))
            invalidate(listOf(CacheKey.FamilyHistory))
            created
        }
    }

    suspend fun replayCreate(body: FamilyHistoryCreate, idempotencyKey: String) {
        replayCreateReturningServerId(body, idempotencyKey)
    }

    suspend fun replayCreateReturningServerId(body: FamilyHistoryCreate, idempotencyKey: String): String =
        api.send(APIRequest.post<FamilyHistoryEntryDTO, _>("/api/family-history", body, idempotencyKey = IdempotencyKey(idempotencyKey))).id

    suspend fun update(id: String, patch: FamilyHistoryPatch): FamilyHistoryEntryDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.updateFamilyHistory, RecordsPayloads.UpdateFamilyHistory(id, patch), key, clientEntityId = id) {
            val updated = api.send(APIRequest.patch<FamilyHistoryEntryDTO, _>("/api/family-history/$id", patch, idempotencyKey = key))
            invalidate(listOf(CacheKey.FamilyHistory))
            updated
        }
    }

    suspend fun replayUpdate(id: String, patch: FamilyHistoryPatch, idempotencyKey: String) {
        api.send(APIRequest.patch<FamilyHistoryEntryDTO, _>("/api/family-history/$id", patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** Stored at once, sent after [hold]. Cancelled while it holds, it never was. */
    suspend fun delete(id: String, hold: suspend () -> Unit = {}): Boolean {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.deleteFamilyHistory, RecordsPayloads.DeleteFamilyHistory(id), key, clientEntityId = id, hold = hold) {
            val deleted = api.send(APIRequest.delete<DeleteRecordResult>("/api/family-history/$id", idempotencyKey = key)).deleted
            swr?.dropEntries(listOf(id), from = listOf(CacheKey.FamilyHistory))
            deleted
        }
    }

    suspend fun replayDelete(id: String, idempotencyKey: String) {
        api.send(APIRequest.delete<DeleteRecordResult>("/api/family-history/$id", idempotencyKey = IdempotencyKey(idempotencyKey)))
        swr?.dropEntries(listOf(id), from = listOf(CacheKey.FamilyHistory))
    }

    private suspend fun invalidate(keys: List<CacheKey>) {
        swr?.invalidate(keys)
    }

    private suspend inline fun <reified Payload, Result> writeAhead(
        kind: OutboxKind,
        payload: Payload,
        key: IdempotencyKey,
        clientEntityId: String? = null,
        noinline hold: suspend () -> Unit = {},
        noinline send: suspend () -> Result,
    ): Result = outbox.writeAhead(
        OutboxQueue.Operation(kind = kind, payload = OutboxQueue.Payloads.encode(payload), idempotencyKey = key.raw, clientEntityId = clientEntityId),
        hold = hold,
        send = send,
    )

    companion object {
        /** Gone already, or somebody else's. */
        fun isNotFound(error: Throwable): Boolean = error is HLError.Server && error.status == 404
    }
}

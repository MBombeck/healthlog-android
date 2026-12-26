package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyDTO
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.DeleteRecordResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError

/** The allergies. An actor in Swift, without state here. */
class AllergiesRepository(
    private val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
) {
    /** The newest first. A list the server cut is asked for once more at its most. */
    suspend fun list(limit: Int = 100, includeInactive: Boolean? = null): List<AllergyDTO> {
        val query = listOfNotNull("limit" to limit.toString(), includeInactive?.let { "includeInactive" to it.toString() })
        suspend fun networkFetch(): List<AllergyDTO> =
            CappedListReader.readUpToCeiling(api, "/api/allergies", query, limit = limit, ceiling = CappedListReader.allergiesCeiling)
        if (swr != null && includeInactive != false) return swr.fetchCachingFirst(CacheKey.Allergies) { networkFetch() }
        return networkFetch()
    }

    suspend fun get(id: String): AllergyDTO = api.send(APIRequest.get<AllergyDTO>("/api/allergies/$id"))

    suspend fun create(body: AllergyCreate, clientEntityId: String? = null): AllergyDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.createAllergy, RecordsPayloads.CreateAllergy(body), key, clientEntityId) {
            val created = api.send(APIRequest.post<AllergyDTO, _>("/api/allergies", body, idempotencyKey = key))
            invalidate(listOf(CacheKey.Allergies))
            created
        }
    }

    suspend fun replayCreate(body: AllergyCreate, idempotencyKey: String) {
        replayCreateReturningServerId(body, idempotencyKey)
    }

    /** With the id the server gave, so what waits for the record finds it. */
    suspend fun replayCreateReturningServerId(body: AllergyCreate, idempotencyKey: String): String =
        api.send(APIRequest.post<AllergyDTO, _>("/api/allergies", body, idempotencyKey = IdempotencyKey(idempotencyKey))).id

    suspend fun update(id: String, patch: AllergyPatch): AllergyDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.updateAllergy, RecordsPayloads.UpdateAllergy(id, patch), key, clientEntityId = id) {
            val updated = api.send(APIRequest.patch<AllergyDTO, _>("/api/allergies/$id", patch, idempotencyKey = key))
            invalidate(listOf(CacheKey.Allergies))
            updated
        }
    }

    suspend fun replayUpdate(id: String, patch: AllergyPatch, idempotencyKey: String) {
        api.send(APIRequest.patch<AllergyDTO, _>("/api/allergies/$id", patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** Stored at once, sent after [hold]. Cancelled while it holds, it never was. */
    suspend fun delete(id: String, hold: suspend () -> Unit = {}): Boolean {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.deleteAllergy, RecordsPayloads.DeleteAllergy(id), key, clientEntityId = id, hold = hold) {
            val deleted = api.send(APIRequest.delete<DeleteRecordResult>("/api/allergies/$id", idempotencyKey = key)).deleted
            swr?.dropEntries(listOf(id), from = listOf(CacheKey.Allergies))
            deleted
        }
    }

    suspend fun replayDelete(id: String, idempotencyKey: String) {
        api.send(APIRequest.delete<DeleteRecordResult>("/api/allergies/$id", idempotencyKey = IdempotencyKey(idempotencyKey)))
        swr?.dropEntries(listOf(id), from = listOf(CacheKey.Allergies))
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

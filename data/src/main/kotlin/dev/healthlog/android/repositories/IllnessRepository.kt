package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.models.illness.DeleteIllnessEpisodeResult
import dev.healthlog.android.models.illness.IllnessCorrelationDTO
import dev.healthlog.android.models.illness.IllnessDayLogDTO
import dev.healthlog.android.models.illness.IllnessDayLogList
import dev.healthlog.android.models.illness.IllnessDayLogNullable
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessEpisodePatch
import dev.healthlog.android.models.illness.IllnessInsightsDTO
import dev.healthlog.android.models.illness.IllnessResolveBody
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError

/** The episodes of illness with their days and findings. An actor in Swift, without state here. */
class IllnessRepository(private val api: APIClientProtocol, private val outbox: OutboxQueue) {
    /** Every page, the newest first. */
    suspend fun episodes(limit: Int = 100, includeResolved: Boolean = true): List<IllnessEpisodeDTO> = CappedListReader.readAllPages(
        api,
        "/api/illness/episodes",
        query = listOf("limit" to limit.toString(), "includeResolved" to includeResolved.toString()),
    ) { page: List<IllnessEpisodeDTO> -> page }

    suspend fun episode(id: String): IllnessEpisodeDTO = api.send(APIRequest.get<IllnessEpisodeDTO>("/api/illness/episodes/$id"))

    /** Null for a day without a log. */
    suspend fun dayLog(episodeId: String, date: String): IllnessDayLogDTO? =
        api.send(APIRequest.get<IllnessDayLogNullable>("/api/illness/episodes/$episodeId/day-logs", query = listOf("date" to date))).dayLog

    suspend fun dayLogs(episodeId: String, limit: Int = 200, offset: Int = 0, sortDir: String? = null): IllnessDayLogList {
        val query = listOfNotNull("limit" to limit.toString(), "offset" to offset.toString(), sortDir?.let { "sortDir" to it })
        return api.send(APIRequest.get<IllnessDayLogList>("/api/illness/episodes/$episodeId/day-logs", query = query))
    }

    suspend fun correlation(episodeId: String): IllnessCorrelationDTO =
        api.send(APIRequest.get<IllnessCorrelationDTO>("/api/illness/episodes/$episodeId/correlation"))

    suspend fun insights(windowDays: Int? = null, includeRecoveryGap: Boolean = false): IllnessInsightsDTO {
        val query = listOfNotNull("includeRecoveryGap" to includeRecoveryGap.toString(), windowDays?.let { "windowDays" to it.toString() })
        return api.send(APIRequest.get<IllnessInsightsDTO>("/api/illness/insights", query = query))
    }

    /** [clientEntityId] is the id the page shows until the server gives one. What is done to the episode meanwhile finds it by that. */
    suspend fun createEpisode(body: IllnessEpisodeCreate, clientEntityId: String? = null): IllnessEpisodeDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.createIllnessEpisode, IllnessOutboxPayloads.CreateIllnessEpisode(body), key, clientEntityId) {
            api.send(APIRequest.post<IllnessEpisodeDTO, _>("/api/illness/episodes", body, idempotencyKey = key))
        }
    }

    /** With the id the server gave, so what waits for the episode finds it. */
    suspend fun replayCreateEpisode(body: IllnessEpisodeCreate, idempotencyKey: String): String =
        api.send(APIRequest.post<IllnessEpisodeDTO, _>("/api/illness/episodes", body, idempotencyKey = IdempotencyKey(idempotencyKey))).id

    suspend fun updateEpisode(id: String, patch: IllnessEpisodePatch): IllnessEpisodeDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.updateIllnessEpisode, IllnessOutboxPayloads.UpdateIllnessEpisode(id, patch), key, clientEntityId = id) {
            api.send(APIRequest.patch<IllnessEpisodeDTO, _>("/api/illness/episodes/$id", patch, idempotencyKey = key))
        }
    }

    suspend fun replayUpdateEpisode(id: String, patch: IllnessEpisodePatch, idempotencyKey: String) {
        api.send(APIRequest.patch<IllnessEpisodeDTO, _>("/api/illness/episodes/$id", patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** Soft: the same episode comes back with [restore]. */
    suspend fun deleteEpisode(id: String): Boolean {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.deleteIllnessEpisode, IllnessOutboxPayloads.DeleteIllnessEpisode(id), key, clientEntityId = id) {
            api.send(APIRequest.delete<DeleteIllnessEpisodeResult>("/api/illness/episodes/$id", idempotencyKey = key)).deleted
        }
    }

    suspend fun replayDeleteEpisode(id: String, idempotencyKey: String) {
        api.send(APIRequest.delete<DeleteIllnessEpisodeResult>("/api/illness/episodes/$id", idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    suspend fun restore(id: String): IllnessEpisodeDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.restoreIllnessEpisode, IllnessOutboxPayloads.RestoreIllnessEpisode(id), key, clientEntityId = id) {
            api.send(APIRequest.post<IllnessEpisodeDTO, _>("/api/illness/episodes/$id/restore", EmptyPayload(), idempotencyKey = key))
        }
    }

    suspend fun replayRestore(id: String, idempotencyKey: String) {
        api.send(APIRequest.post<IllnessEpisodeDTO, _>("/api/illness/episodes/$id/restore", EmptyPayload(), idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    suspend fun resolveEpisode(id: String, resolvedAt: String? = null): IllnessEpisodeDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.resolveIllnessEpisode, IllnessOutboxPayloads.ResolveIllnessEpisode(id, resolvedAt), key, clientEntityId = id) {
            api.send(APIRequest.patch<IllnessEpisodeDTO, _>("/api/illness/episodes/$id/resolve", IllnessResolveBody(resolvedAt), idempotencyKey = key))
        }
    }

    suspend fun replayResolveEpisode(id: String, resolvedAt: String?, idempotencyKey: String) {
        api.send(
            APIRequest.patch<IllnessEpisodeDTO, _>(
                "/api/illness/episodes/$id/resolve", IllnessResolveBody(resolvedAt), idempotencyKey = IdempotencyKey(idempotencyKey),
            ),
        )
    }

    /** One log for each day: a second write of the same day takes its place. */
    suspend fun upsertDayLog(episodeId: String, body: IllnessDayLogUpsert): IllnessDayLogDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.upsertIllnessDayLog, IllnessOutboxPayloads.UpsertIllnessDayLog(episodeId, body), key, clientEntityId = episodeId) {
            api.send(APIRequest.post<IllnessDayLogDTO, _>("/api/illness/episodes/$episodeId/day-logs", body, idempotencyKey = key))
        }
    }

    suspend fun replayUpsertDayLog(episodeId: String, body: IllnessDayLogUpsert, idempotencyKey: String) {
        api.send(APIRequest.post<IllnessDayLogDTO, _>("/api/illness/episodes/$episodeId/day-logs", body, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** The symptoms go with the module of the illnesses. */
    suspend fun replayCreateSymptomEvent(body: SymptomEventCreate, idempotencyKey: String) =
        SymptomEventsRepository(api).replayCreate(body, idempotencyKey = idempotencyKey)

    private suspend inline fun <reified Payload, Result> writeAhead(
        kind: OutboxKind,
        payload: Payload,
        key: IdempotencyKey,
        clientEntityId: String? = null,
        noinline send: suspend () -> Result,
    ): Result = outbox.writeAhead(
        OutboxQueue.Operation(kind = kind, payload = OutboxQueue.Payloads.encode(payload), idempotencyKey = key.raw, clientEntityId = clientEntityId),
        send = send,
    )

    companion object {
        /** The module is off, for the person or for everybody. */
        fun isIllnessDisabled(error: Throwable): Boolean = when (error) {
            is HLError.ModuleDisabled -> error.module == "illness"
            is HLError.Server -> error.status == 403 && (error.code == null || error.code == "illness.disabled")
            else -> false
        }

        /** An ongoing chronic condition has no end. */
        fun isChronicNoResolve(error: Throwable): Boolean = error is HLError.Server && error.status == 422 &&
            (error.code == "illness.episode.chronic-no-resolve" || "chronic-no-resolve" in error.message)

        fun isNotFound(error: Throwable): Boolean = error is HLError.Server && error.status == 404
    }
}

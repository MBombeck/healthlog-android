package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.DeletedFlagResponse
import dev.healthlog.android.models.labs.LabOverviewResponse
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultDetailDTO
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.labs.LabsListLayout
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.models.labs.ListBiomarkersResponse
import dev.healthlog.android.models.labs.ListLabResultsResponse
import dev.healthlog.android.models.labs.ModuleListLayoutResponse
import dev.healthlog.android.models.labs.RestoreLabResultsRequest
import dev.healthlog.android.models.labs.RestoreLabResultsResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError

/**
 * Lab readings and the catalogue of markers. The two lists are kept, so the
 * page can be read without a network; filtered, paged and single reads ask the
 * server. Every write is in the outbox before it goes out. An actor in Swift.
 */
class LabsRepository(
    internal val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
) {
    // MARK: - Reads

    suspend fun labs(
        biomarkerId: String? = null,
        analyte: String? = null,
        panel: String? = null,
        from: String? = null,
        to: String? = null,
        limit: Int = 100,
        offset: Int = 0,
        sortDir: String = "desc",
    ): ListLabResultsResponse {
        val query = buildList {
            biomarkerId?.let { add("biomarkerId" to it) }
            analyte?.let { add("analyte" to it) }
            panel?.let { add("panel" to it) }
            from?.let { add("from" to it) }
            to?.let { add("to" to it) }
            add("limit" to "$limit")
            add("offset" to "$offset")
            add("sortDir" to sortDir)
        }
        suspend fun networkFetch(): ListLabResultsResponse = api.send(APIRequest.get<ListLabResultsResponse>("/api/labs", query = query))
        val isUnfilteredPage = biomarkerId == null && analyte == null && panel == null &&
            from == null && to == null && offset == 0 && sortDir == "desc"
        if (swr != null && isUnfilteredPage) return swr.fetchCachingFirst(CacheKey.LabsResults) { networkFetch() }
        return networkFetch()
    }

    /** Null on a server without the route; the list is then made of [labs]. Not kept: without a network the kept readings stand in. */
    suspend fun labsOverview(): LabOverviewResponse? = try {
        api.send(APIRequest.get<LabOverviewResponse>("/api/labs/overview"))
    } catch (error: HLError.Server) {
        if (error.hasNoRoute || error.refuses(400, 422)) null else throw error
    }

    /** Null on a server without the route. */
    suspend fun labsListLayout(): LabsListLayout? = try {
        api.send(APIRequest.get<ModuleListLayoutResponse>("/api/settings/module-list-layout")).labs
    } catch (error: HLError.Server) {
        if (error.hasNoRoute || error.refuses(400)) null else throw error
    }

    suspend fun biomarkers(): ListBiomarkersResponse {
        suspend fun networkFetch(): ListBiomarkersResponse = api.send(APIRequest.get<ListBiomarkersResponse>("/api/biomarkers"))
        return swr?.fetchCachingFirst(CacheKey.Biomarkers) { networkFetch() } ?: networkFetch()
    }

    /** With its note. */
    suspend fun labDetail(id: String): LabResultDetailDTO = api.send(APIRequest.get<LabResultDetailDTO>("/api/labs/$id"))

    suspend fun biomarker(id: String): BiomarkerDTO = api.send(APIRequest.get<BiomarkerDTO>("/api/biomarkers/$id"))

    // MARK: - Lab-result writes

    /** A caller that saves the same row again after a failure passes the [idempotencyKey] of the first time, so it is written once. */
    suspend fun createLab(body: LabResultCreate, idempotencyKey: IdempotencyKey? = null, clientEntityId: String? = null): LabResultDTO {
        val key = idempotencyKey ?: IdempotencyKey()
        return writeAhead(OutboxKind.createLab, LabsOutboxPayloads.CreateLab(body), key, clientEntityId) {
            api.send(APIRequest.post<LabResultDTO, _>("/api/labs", body, idempotencyKey = key)).also {
                // Filed against a visit, it stands among the links of that visit too.
                invalidate(if (body.encounterId == null) listOf(CacheKey.LabsResults) else listOf(CacheKey.LabsResults, CacheKey.Visits))
            }
        }
    }

    /** The id the server gave it, for what waits under the one the app made up. */
    suspend fun replayCreateLabReturningServerId(body: LabResultCreate, idempotencyKey: String): String =
        api.send(APIRequest.post<LabResultDTO, _>("/api/labs", body, idempotencyKey = IdempotencyKey(idempotencyKey))).id

    suspend fun updateLab(id: String, patch: LabResultPatch): LabResultDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.updateLab, LabsOutboxPayloads.UpdateLab(id, patch), key, clientEntityId = id) {
            try {
                api.send(APIRequest.put<LabResultDTO, _>("/api/labs/$id", patch, idempotencyKey = key)).also { invalidate(listOf(CacheKey.LabsResults)) }
            } catch (refusal: HLError.Server) {
                // What is kept is in the old unit.
                if (LabsRefusal.isMarkerUnitMoved(refusal)) invalidate(listOf(CacheKey.LabsResults, CacheKey.Biomarkers))
                throw refusal
            }
        }
    }

    suspend fun replayUpdateLab(id: String, patch: LabResultPatch, idempotencyKey: String) {
        api.send(APIRequest.put<LabResultDTO, _>("/api/labs/$id", patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    suspend fun deleteLab(id: String) {
        val key = IdempotencyKey()
        writeAhead(OutboxKind.deleteLab, LabsOutboxPayloads.DeleteLab(id), key, clientEntityId = id) {
            api.send(APIRequest.delete<DeletedFlagResponse>("/api/labs/$id", idempotencyKey = key))
            swr?.dropEntries(listOf(id), from = listOf(CacheKey.LabsResults))
        }
    }

    suspend fun replayDeleteLab(id: String, idempotencyKey: String) {
        api.send(APIRequest.delete<DeletedFlagResponse>("/api/labs/$id", idempotencyKey = IdempotencyKey(idempotencyKey)))
        swr?.dropEntries(listOf(id), from = listOf(CacheKey.LabsResults))
    }

    /** Takes deletions back. Answers how many. */
    suspend fun restoreLabs(ids: List<String>): Int {
        if (ids.isEmpty()) return 0
        require(ids.size <= restoreCap) { "labs restore capped at $restoreCap" }
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.restoreLabs, LabsOutboxPayloads.RestoreLabs(ids), key) {
            api.send(APIRequest.post<RestoreLabResultsResponse, _>("/api/labs/restore", RestoreLabResultsRequest(ids), idempotencyKey = key)).restored
                .also { invalidate(listOf(CacheKey.LabsResults)) }
        }
    }

    suspend fun replayRestoreLabs(ids: List<String>, idempotencyKey: String) {
        if (ids.isEmpty()) return
        api.send(
            APIRequest.post<RestoreLabResultsResponse, _>(
                "/api/labs/restore", RestoreLabResultsRequest(ids), idempotencyKey = IdempotencyKey(idempotencyKey),
            ),
        )
    }

    // MARK: - Biomarker writes

    /** A name that is there already answers 409, see [isDuplicateName]. */
    suspend fun createBiomarker(body: BiomarkerCreate, clientEntityId: String? = null): BiomarkerDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.createBiomarker, LabsOutboxPayloads.CreateBiomarker(body), key, clientEntityId) {
            api.send(APIRequest.post<BiomarkerDTO, _>("/api/biomarkers", body, idempotencyKey = key)).also { invalidate(listOf(CacheKey.Biomarkers)) }
        }
    }

    /** With the id the server gave, so what waits for the marker finds it. */
    suspend fun replayCreateBiomarker(body: BiomarkerCreate, idempotencyKey: String): String =
        api.send(APIRequest.post<BiomarkerDTO, _>("/api/biomarkers", body, idempotencyKey = IdempotencyKey(idempotencyKey))).id

    /** The server takes name, unit and range of a reading from here, so both lists are read again. */
    suspend fun updateBiomarker(id: String, patch: BiomarkerPatch): BiomarkerDTO {
        val key = IdempotencyKey()
        return writeAhead(OutboxKind.updateBiomarker, LabsOutboxPayloads.UpdateBiomarker(id, patch), key, clientEntityId = id) {
            api.send(APIRequest.put<BiomarkerDTO, _>("/api/biomarkers/$id", patch, idempotencyKey = key))
                .also { invalidate(listOf(CacheKey.Biomarkers, CacheKey.LabsResults)) }
        }
    }

    suspend fun replayUpdateBiomarker(id: String, patch: BiomarkerPatch, idempotencyKey: String) {
        api.send(APIRequest.put<BiomarkerDTO, _>("/api/biomarkers/$id", patch, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    suspend fun deleteBiomarker(id: String) {
        val key = IdempotencyKey()
        writeAhead(OutboxKind.deleteBiomarker, LabsOutboxPayloads.DeleteBiomarker(id), key, clientEntityId = id) {
            api.send(APIRequest.delete<DeletedFlagResponse>("/api/biomarkers/$id", idempotencyKey = key))
            swr?.dropEntries(listOf(id), from = listOf(CacheKey.Biomarkers, CacheKey.LabsResults))
        }
    }

    suspend fun replayDeleteBiomarker(id: String, idempotencyKey: String) {
        api.send(APIRequest.delete<DeletedFlagResponse>("/api/biomarkers/$id", idempotencyKey = IdempotencyKey(idempotencyKey)))
        swr?.dropEntries(listOf(id), from = listOf(CacheKey.Biomarkers, CacheKey.LabsResults))
    }

    internal suspend fun invalidate(keys: List<CacheKey>) {
        swr?.invalidate(keys)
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
        /** The server takes no more ids at once. */
        const val restoreCap = 200

        /** The area is switched off. Then the page says so; it is no failure. */
        fun isLabsDisabled(error: Throwable): Boolean = when (error) {
            is HLError.ModuleDisabled -> error.module == "labs"
            is HLError.Server -> error.status == 403 && error.code == "module.disabled"
            else -> false
        }

        /** The person has a marker of this name already. */
        fun isDuplicateName(error: Throwable): Boolean = (error as? HLError.Server)?.status == 409 && !LabsRefusal.isMarkerUnitMoved(error)
    }
}

// omitted: encoder: hlJson writes every body
// inlined: replayCreateBiomarkerReturningServerId: replayCreateBiomarker, which answers with that id

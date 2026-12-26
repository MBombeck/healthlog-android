package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.cycle.CycleBulkEntryStatus
import dev.healthlog.android.models.cycle.CycleBulkRequest
import dev.healthlog.android.models.cycle.CycleBulkResponse
import dev.healthlog.android.models.cycle.CycleCalendarResponse
import dev.healthlog.android.models.cycle.CycleCalendarWindow
import dev.healthlog.android.models.cycle.CycleCustomSymptomCreate
import dev.healthlog.android.models.cycle.CycleCustomSymptomDTO
import dev.healthlog.android.models.cycle.CycleCustomSymptomDeleteResponse
import dev.healthlog.android.models.cycle.CycleCustomSymptomPatch
import dev.healthlog.android.models.cycle.CycleCustomSymptomsResponse
import dev.healthlog.android.models.cycle.CycleDayLogDTO
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleDayLogPatchResult
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleInsightsDTO
import dev.healthlog.android.models.cycle.CycleListResponse
import dev.healthlog.android.models.cycle.CyclePeriodOutcome
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.cycle.CyclePrefsPatch
import dev.healthlog.android.models.cycle.CycleProfileDTO
import dev.healthlog.android.models.cycle.CyclePurgeResponse
import dev.healthlog.android.models.cycle.CycleVerdictSnapshot
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.sendEnvelope
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** The cycle on the server. Days and periods are written through the outbox. An actor in Swift. */
class CycleRepository(
    /** For `CycleRepository+StartChanges`. */
    internal val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val isolation = dispatcher.limitedParallelism(1)

    /** Told when a period that waited has reached the server. */
    private var onBoundaryReplayed: (suspend () -> Unit)? = null
    private var boundaryReplayedBeforeSink = false

    /** Every stretch of the calendar this session read, so that a wipe leaves none behind. */
    private val fetchedCalendarWindows = mutableSetOf<CycleCalendarWindow>()

    // MARK: - Reads

    suspend fun calendar(from: String, to: String, dayAnchor: String): CycleCalendarResponse {
        withContext(isolation) { fetchedCalendarWindows += CycleCalendarWindow(from, to, dayAnchor) }
        suspend fun networkFetch() = api.send(APIRequest.get<CycleCalendarResponse>("/api/cycle/calendar", query = listOf("from" to from, "to" to to)))
        return swr?.fetchCachingFirst(CacheKey.CycleCalendar(from = from, to = to, day = dayAnchor)) { networkFetch() } ?: networkFetch()
    }

    suspend fun cycles(limit: Int = 24): CycleListResponse {
        suspend fun networkFetch() = api.send(APIRequest.get<CycleListResponse>("/api/cycle/cycles", query = listOf("limit" to "$limit")))
        return swr?.fetchCachingFirst(CacheKey.CycleCycles(limit)) { networkFetch() } ?: networkFetch()
    }

    suspend fun profile(): CycleProfileDTO {
        suspend fun networkFetch() = api.send(APIRequest.get<CycleProfileDTO>("/api/cycle/profile"))
        return swr?.fetchCachingFirst(CacheKey.CycleProfile) { networkFetch() } ?: networkFetch()
    }

    /** Null for a day nobody noted anything on. */
    suspend fun dayLog(date: String): CycleDayLogDTO? =
        api.sendEnvelope(APIRequest.get<CycleDayLogDTO>("/api/cycle/day-logs", query = listOf("date" to date))).first

    suspend fun customSymptoms(): List<CycleCustomSymptomDTO> {
        suspend fun networkFetch() = api.send(APIRequest.get<CycleCustomSymptomsResponse>("/api/cycle/symptoms/custom"))
        return (swr?.fetchCachingFirst(CacheKey.CycleCustomSymptoms) { networkFetch() } ?: networkFetch()).symptoms
    }

    suspend fun insights(): CycleInsightsDTO {
        suspend fun networkFetch() = api.send(APIRequest.get<CycleInsightsDTO>("/api/cycle/insights"))
        return swr?.fetchCachingFirst(CacheKey.CycleInsights) { networkFetch() } ?: networkFetch()
    }

    // MARK: - Writes

    suspend fun logDayLog(write: CycleDayLogWrite): CycleDayLogDTO {
        val key = IdempotencyKey()
        val op = OutboxQueue.Operation(
            kind = OutboxKind.logCycleDayLog, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.LogCycleDayLog(write)), idempotencyKey = key.raw,
        )
        return outbox.writeAhead(op) {
            api.send(APIRequest.post<CycleDayLogDTO, _>("/api/cycle/day-logs", write, idempotencyKey = key)).also { invalidateTimeline() }
        }
    }

    /** The way that can also clear a field. */
    suspend fun updateDayLogReportingStarts(id: String, patch: CycleDayLogPatch): CycleDayLogPatchResult {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateCycleDayLog(id, patch))
        val op = OutboxQueue.Operation(kind = OutboxKind.updateCycleDayLog, payload = payload, idempotencyKey = key.raw)
        return outbox.writeAhead(op) { patchDayLog(id, patch, key) }
    }

    suspend fun period(request: CyclePeriodRequest): CyclePeriodOutcome {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.CyclePeriod(request))
        val op = OutboxQueue.Operation(kind = OutboxKind.cyclePeriod, payload = payload, idempotencyKey = key.raw)
        return outbox.writeAhead(op) {
            api.send(APIRequest.post<CyclePeriodOutcome, _>("/api/cycle/period", request, idempotencyKey = key)).also { invalidateTimeline() }
        }
    }

    suspend fun updatePrefs(patch: CyclePrefsPatch): CycleProfileDTO =
        api.send(APIRequest.patch<CycleProfileDTO, _>("/api/auth/me/cycle-prefs", patch)).also { invalidateProfileAndCalendar() }

    suspend fun createCustomSymptom(create: CycleCustomSymptomCreate): CycleCustomSymptomDTO =
        api.send(APIRequest.post<CycleCustomSymptomDTO, _>("/api/cycle/symptoms/custom", create)).also { invalidateSymptoms() }

    suspend fun updateCustomSymptom(key: String, patch: CycleCustomSymptomPatch): CycleCustomSymptomDTO =
        api.send(APIRequest.patch<CycleCustomSymptomDTO, _>("/api/cycle/symptoms/custom/$key", patch)).also { invalidateSymptoms() }

    /** The days keep it. */
    suspend fun softDeleteCustomSymptom(key: String): CycleCustomSymptomDeleteResponse =
        api.send(APIRequest.delete<CycleCustomSymptomDeleteResponse>("/api/cycle/symptoms/custom/$key"))
            .also { swr?.dropEntries(listOf(key), from = listOf(CacheKey.CycleCustomSymptoms, CacheKey.CycleInsights), idField = "key") }

    private suspend fun invalidateSymptoms() {
        swr?.invalidate(listOf(CacheKey.CycleCustomSymptoms, CacheKey.CycleInsights))
    }

    suspend fun invalidateInsights() {
        swr?.invalidate(listOf(CacheKey.CycleInsights))
    }

    // MARK: - The stored verdict

    suspend fun persistVerdict(snapshot: CycleVerdictSnapshot) {
        swr?.writeThrough(CacheKey.CycleVerdict, snapshot)
    }

    suspend fun forgetVerdict() {
        swr?.remove(listOf(CacheKey.CycleVerdict))
    }

    suspend fun storedVerdict(): CycleVerdictSnapshot? = swr?.peek<CycleVerdictSnapshot>(CacheKey.CycleVerdict)?.value

    /**
     * Everything about the cycle, for good. Never kept for later: a wipe nobody
     * sees happen would be a promise nobody can check. What waits to be sent is
     * settled with it, see [wipingCycle].
     */
    suspend fun purgeAll(): CyclePurgeResponse = try {
        outbox.wipingCycle { api.send(APIRequest.delete<CyclePurgeResponse>("/api/cycle/all")) }.also { forgetEverythingStored() }
    } catch (error: Exception) {
        // It may be gone on the server, so nothing old is shown either.
        if (isPurgeUnsettled) withContext(NonCancellable) { forgetEverythingStored() }
        throw error
    }

    /** The server never said whether it deleted. Entries from before that are held. */
    val isPurgeUnsettled: Boolean
        get() = outbox.isCycleWipeUnsettled

    /** Sends the entries that are held all the same. */
    suspend fun keepWaitingEntries() = outbox.keepCycleEntriesAfterWipe()

    private suspend fun forgetEverythingStored() {
        val windows = withContext(isolation) { (fetchedCalendarWindows + CycleCalendarWindow.default).also { fetchedCalendarWindows.clear() } }
        swr?.remove(
            windows.map { CacheKey.CycleCalendar(from = it.from, to = it.to, day = it.dayAnchor) } + listOf(
                CacheKey.CycleCycles(limit = 24),
                CacheKey.CycleProfile,
                CacheKey.CycleCustomSymptoms,
                CacheKey.CycleInsights,
                // A stored verdict names a date too.
                CacheKey.CycleVerdict,
            ),
        )
    }

    // MARK: - Bulk drain

    suspend fun bulk(entries: List<CycleDayLogWrite>, idempotencyKey: IdempotencyKey = IdempotencyKey()): CycleBulkResponse {
        require(entries.size <= bulkCap) { "cycle bulk drain capped at $bulkCap" }
        return api.send(APIRequest.post<CycleBulkResponse, _>("/api/cycle/day-logs/bulk", CycleBulkRequest(entries), idempotencyKey = idempotencyKey))
    }

    // MARK: - Outbox replay paths

    /** Through the bulk route: the same day is the same row there, however often it comes. */
    suspend fun replayLogDayLog(write: CycleDayLogWrite, idempotencyKey: String) {
        val response = bulk(listOf(write), IdempotencyKey(idempotencyKey))
        // A 200 alone is no storing.
        val result = response.entries.firstOrNull { it.index == 0 }
            ?: throw HLError.Network(HLError.Underlying.Other("cycle day-log replay: no per-entry result"))
        if (result.status == CycleBulkEntryStatus.skipped && !isFinalSkip(result.reason)) {
            throw HLError.Network(HLError.Underlying.Other("cycle day-log replay not stored: ${result.reason ?: "no reason"}"))
        }
    }

    suspend fun replayUpdateDayLog(id: String, patch: CycleDayLogPatch, idempotencyKey: String): CycleDayLogDTO =
        patchDayLog(id, patch, IdempotencyKey(idempotencyKey)).dayLog

    suspend fun replayDeleteDayLog(id: String, idempotencyKey: String) {
        deleteReportingStarts("/api/cycle/day-logs/$id", IdempotencyKey(idempotencyKey))
        invalidateTimeline()
    }

    suspend fun replayPeriod(request: CyclePeriodRequest, idempotencyKey: String) {
        api.send(APIRequest.post<EmptyResponse, _>("/api/cycle/period", request, idempotencyKey = IdempotencyKey(idempotencyKey)))
        invalidateTimeline()
        val sink = withContext(isolation) { onBoundaryReplayed.also { if (it == null) boundaryReplayedBeforeSink = true } }
        sink?.invoke()
    }

    /** Also catches up on what was sent before anybody listened. */
    suspend fun attachBoundaryReplaySink(sink: suspend () -> Unit) {
        val missed = withContext(isolation) {
            onBoundaryReplayed = sink
            boundaryReplayedBeforeSink.also { boundaryReplayedBeforeSink = false }
        }
        if (missed) sink()
    }

    private suspend fun invalidateTimeline() {
        val window = CycleCalendarWindow.default
        swr?.invalidate(
            listOf(
                CacheKey.CycleCalendar(from = window.from, to = window.to, day = window.dayAnchor),
                CacheKey.CycleCycles(limit = 24),
                CacheKey.CycleInsights,
            ),
        )
    }

    private suspend fun invalidateProfileAndCalendar() {
        val window = CycleCalendarWindow.default
        swr?.invalidate(
            listOf(CacheKey.CycleProfile, CacheKey.CycleCalendar(from = window.from, to = window.to, day = window.dayAnchor), CacheKey.CycleInsights),
        )
    }

    private suspend fun patchDayLog(id: String, patch: CycleDayLogPatch, idempotencyKey: IdempotencyKey): CycleDayLogPatchResult =
        api.send(APIRequest.patch<CycleDayLogPatchResult, _>("/api/cycle/day-logs/$id", patch, idempotencyKey = idempotencyKey)).also { invalidateTimeline() }

    companion object {
        /** The route takes no more at once. */
        const val bulkCap = 500

        /** The account has the cycle off. */
        fun isCycleDisabled(error: Throwable): Boolean =
            error is HLError.ModuleDisabled && error.module == ModuleKey.cycle.wireKey ||
                error is HLError.Server && error.status == 403 && error.code == "cycle.disabled"

        internal const val unstableExternalIdReason = "unstable_external_id"
        internal const val deletedInHealthLogReason = "deleted_in_healthlog"

        /** Sending again would change nothing about these. */
        internal val finalSkipReasons: Set<String> = setOf(unstableExternalIdReason, deletedInHealthLogReason)

        internal fun isFinalSkip(reason: String?): Boolean = reason in finalSkipReasons
    }
}
// omitted: enqueueDurableDayLog: days read from the health data of the phone, with the sync module
// omitted: writeAhead: the queue has it
// omitted: deleteDayLogRequest: two lines, in `replayDeleteDayLog`, its only caller

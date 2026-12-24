package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.mentalhealth.CreateAssessmentRequest
import dev.healthlog.android.models.mentalhealth.CreateAssessmentResponse
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDetailDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthHistoryResponse
import dev.healthlog.android.models.mentalhealth.MentalHealthHistorySnapshot
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import java.net.URLEncoder

/** The self-checks on the server. Answers are never logged. An actor in Swift; it holds nothing that changes. */
class MentalHealthRepository(
    private val api: APIClientProtocol,
    private val outbox: OutboxQueue,
    private val swr: SWRCoordinator? = null,
) {
    // MARK: - Reads

    suspend fun history(instrument: MentalHealthInstrument? = null, limit: Int = 100, offset: Int = 0): List<MentalHealthAssessmentDTO> {
        if (instrument == null && offset == 0) return historySnapshot(limit).assessments
        val query = listOf("limit" to "$limit", "offset" to "$offset") + listOfNotNull(instrument?.let { "instrument" to it.rawValue })
        if (offset == 0) return readWhole(query).assessments
        return api.send(APIRequest.get<MentalHealthHistoryResponse>("/api/mental-health/assessments", query = query)).assessments
    }

    /** Every questionnaire, with the server's trends of the same answer. */
    suspend fun historySnapshot(limit: Int = 100): MentalHealthHistorySnapshot {
        suspend fun networkFetch() = readWhole(listOf("limit" to "$limit", "offset" to "0"))
        return swr?.fetchCachingFirst(CacheKey.MentalHealthHistory) { networkFetch() } ?: networkFetch()
    }

    /** The next read asks the server. */
    suspend fun forgetHistory() {
        swr?.invalidate(listOf(CacheKey.MentalHealthHistory))
    }

    /** Reads on while the server says that it cut the list. */
    private suspend fun readWhole(query: List<Pair<String, String>>): MentalHealthHistorySnapshot {
        val (rows, first) = CappedListReader.readAllPagesKeepingFirst(api, "/api/mental-health/assessments", query) { page: MentalHealthHistoryResponse ->
            page.assessments
        }
        return MentalHealthHistorySnapshot(rows, first?.trends.orEmpty())
    }

    /** One check-in with its answers. */
    suspend fun assessment(id: String): MentalHealthAssessmentDetailDTO {
        val encoded = URLEncoder.encode(id, "UTF-8").replace("+", "%20")
        return api.send(APIRequest.get<MentalHealthAssessmentDetailDTO>("/api/mental-health/assessments/$encoded"))
    }

    // MARK: - Write

    suspend fun submit(body: CreateAssessmentRequest): CreateAssessmentResponse {
        val key = body.externalId?.let { IdempotencyKey(it) } ?: IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(CreateMentalHealthAssessment(body))
        val op = OutboxQueue.Operation(kind = OutboxKind.createMentalHealthAssessment, payload = payload, idempotencyKey = key.raw)
        return outbox.writeAhead(op) { post(body, key).also { swr?.invalidate(listOf(CacheKey.MentalHealthHistory)) } }
    }

    suspend fun replaySubmit(body: CreateAssessmentRequest, idempotencyKey: String) {
        post(body, IdempotencyKey(idempotencyKey))
    }

    private suspend fun post(body: CreateAssessmentRequest, key: IdempotencyKey): CreateAssessmentResponse =
        api.send(APIRequest.post<CreateAssessmentResponse, _>("/api/mental-health/assessments", body, idempotencyKey = key))
}
// omitted: writeAhead: the queue has it

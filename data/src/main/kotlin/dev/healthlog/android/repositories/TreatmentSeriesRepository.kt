package dev.healthlog.android.repositories

import dev.healthlog.android.models.TreatmentSeriesCapability
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.TreatmentSeriesList
import dev.healthlog.android.models.TreatmentSeriesWrite
import dev.healthlog.android.models.records.DeleteRecordResult
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.UserDefaults
import kotlinx.coroutines.CancellationException

/** The series of treatments and their visits. Nothing waits in the queue: whoever writes one sees the answer in the open sheet. */
class TreatmentSeriesRepository(private val api: APIClientProtocol, private val defaults: UserDefaults = UserDefaults.standard) {
    /** The open ones first. Also says whether the server has them at all. */
    suspend fun list(): List<TreatmentSeriesDTO> {
        val answer = try {
            api.send(APIRequest.get<TreatmentSeriesList>("/api/treatment-series"))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.of(error), defaults = defaults)
            throw error
        }
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.available, defaults = defaults)
        return answer.series
    }

    /** With its visits. */
    suspend fun series(id: String): TreatmentSeriesDTO = api.send(APIRequest.get<TreatmentSeriesDTO>("/api/treatment-series/$id"))

    suspend fun create(body: TreatmentSeriesWrite, idempotencyKey: IdempotencyKey = IdempotencyKey()): TreatmentSeriesDTO =
        api.send(APIRequest.post<TreatmentSeriesDTO, _>("/api/treatment-series", body, idempotencyKey = idempotencyKey))

    suspend fun update(id: String, body: TreatmentSeriesWrite): TreatmentSeriesDTO =
        api.send(APIRequest.patch<TreatmentSeriesDTO, _>("/api/treatment-series/$id", body))

    /** Its sessions stay the visits they are. */
    suspend fun delete(id: String) {
        api.send(APIRequest.delete<DeleteRecordResult>("/api/treatment-series/$id"))
    }
}

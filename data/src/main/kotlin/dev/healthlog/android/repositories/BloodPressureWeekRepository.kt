package dev.healthlog.android.repositories

import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.BloodPressureWeekEnvelope
import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey

/** What the week of blood pressure asks of the server. A seam, so the model and the sheet are tested without a network. */
interface BloodPressureWeekServing {
    /** The running week, else the one finished last; null without one. */
    suspend fun current(): BloodPressureWeek?
    suspend fun start(start: BloodPressureWeekStart, idempotencyKey: IdempotencyKey): BloodPressureWeek?
    suspend fun end(id: String)
}

/**
 * `/api/measurements/blood-pressure/home-week`, only behind
 * `measurements.bp-home-week`. No cache, because every reading of the day changes
 * the answer, and no outbox, because a week that starts later than the person
 * thinks would be a wrong week.
 */
class BloodPressureWeekRepository(private val api: APIClientProtocol) : BloodPressureWeekServing {
    override suspend fun current(): BloodPressureWeek? = api.send(APIRequest.get<BloodPressureWeekEnvelope>(path)).week

    override suspend fun start(start: BloodPressureWeekStart, idempotencyKey: IdempotencyKey): BloodPressureWeek? =
        api.send(APIRequest.post<BloodPressureWeekEnvelope, _>(path, start, idempotencyKey = idempotencyKey)).week

    override suspend fun end(id: String) {
        api.send(APIRequest<BloodPressureWeekEnvelope>(method = HTTPMethod.post, path = "$path/${VisitsRepository.escaped(id)}/cancel"))
    }

    companion object {
        const val path = "/api/measurements/blood-pressure/home-week"

        /** 409 on a start while a week still runs. */
        const val alreadyActiveCode = "bpHomeWeek.alreadyActive"

        /** 409 and 404 on ending a week that no longer runs. */
        const val notActiveCode = "bpHomeWeek.notActive"
        const val notFoundCode = "bpHomeWeek.notFound"
    }
}

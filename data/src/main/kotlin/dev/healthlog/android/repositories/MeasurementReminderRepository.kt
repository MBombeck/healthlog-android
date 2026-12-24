package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.MeasurementReminderCompletion
import dev.healthlog.android.models.MeasurementReminderCreate
import dev.healthlog.android.models.MeasurementReminderHistoryPage
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MeasurementReminderSkip
import dev.healthlog.android.models.MeasurementReminderSnooze
import dev.healthlog.android.models.MeasurementReminderSnoozeResult
import dev.healthlog.android.models.MeasurementReminderUpdate
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey

/** The reminders of check-ups. Nothing here waits in the outbox: whoever changes one looks at it and hears that it failed. */
class MeasurementReminderRepository(private val api: APIClientProtocol) {
    /** What is due first stands first. */
    suspend fun list(): List<MeasurementReminderRow> = api.send(APIRequest.get<List<MeasurementReminderRow>>(basePath))

    /** [idempotencyKey] stays the same over every try of one form: with a new one each time a lost answer makes two reminders. */
    suspend fun create(body: MeasurementReminderCreate, idempotencyKey: IdempotencyKey): MeasurementReminderRow =
        api.send(APIRequest.post<MeasurementReminderRow, _>(basePath, body, idempotencyKey = idempotencyKey))

    suspend fun update(id: String, patch: MeasurementReminderUpdate): MeasurementReminderRow =
        api.send(APIRequest.patch<MeasurementReminderRow, _>("$basePath/$id", patch))

    suspend fun delete(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>("$basePath/$id"))

    /** Only when the person says so. A reading settles its reminder on the server. */
    suspend fun satisfy(id: String): MeasurementReminderRow = api.send(APIRequest.post<MeasurementReminderRow, _>("$basePath/$id/satisfy", EmptyPayload()))

    suspend fun complete(id: String): MeasurementReminderCompletion =
        api.send(APIRequest.post<MeasurementReminderCompletion, _>("$basePath/$id/complete", EmptyPayload()))

    /** This route takes no body at all. */
    suspend fun skip(id: String): MeasurementReminderSkip =
        api.send(APIRequest<MeasurementReminderSkip>(method = HTTPMethod.post, path = "$basePath/$id/skip"))

    /** [until] is a day, see [MeasurementReminderSnooze.day]. */
    suspend fun snooze(id: String, until: String): MeasurementReminderRow =
        api.send(APIRequest.post<MeasurementReminderSnoozeResult, _>("$basePath/$id/snooze", MeasurementReminderSnooze(until))).reminder

    /** Sent only what the caller names. A window out of bounds is for the server to refuse. */
    suspend fun history(id: String, limit: Int? = null, offset: Int? = null): MeasurementReminderHistoryPage = api.send(
        APIRequest.get<MeasurementReminderHistoryPage>(
            "$basePath/$id/history",
            query = listOfNotNull(limit?.let { "limit" to "$it" }, offset?.let { "offset" to "$it" }),
        ),
    )

    private companion object {
        const val basePath = "/api/measurement-reminders"
    }
}

// omitted: EmptyBody: EmptyPayload

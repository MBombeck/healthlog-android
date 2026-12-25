package dev.healthlog.android.repositories

import dev.healthlog.android.models.LifeEvent
import dev.healthlog.android.models.LifeEventList
import dev.healthlog.android.models.LifeEventWrite
import dev.healthlog.android.models.TimelineReadiness
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.services.IdempotencyKey

/**
 * The person's life events and what the timeline still lacks.
 *
 * For the owner only: the server refuses every grant on a shared record, and no
 * such request goes out while another record is selected. No cache and no outbox:
 * title and note never touch the storage of the phone, and the form stays open
 * with everything typed when a save fails.
 */
class LifeEventsRepository(private val api: APIClientProtocol) {
    suspend fun list(): List<LifeEvent> = api.send(APIRequest.get<LifeEventList>(path)).events

    /** The key makes a repeated send of the same body land once. The answer is the event as filed, which a changed form then edits. */
    suspend fun create(body: LifeEventWrite, idempotencyKey: IdempotencyKey): LifeEvent =
        api.send(APIRequest.post<LifeEvent, _>(path, body, idempotencyKey = idempotencyKey))

    suspend fun update(id: String, patch: LifeEventWrite) = api.sendVoid(APIRequest.patch<EmptyPayload, _>(path(id), patch))

    suspend fun delete(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>(path(id)))

    suspend fun readiness(): TimelineReadiness = api.send(APIRequest.get<TimelineReadiness>(readinessPath))

    companion object {
        const val path = "/api/life-events"
        const val readinessPath = "/api/timeline/readiness"

        internal fun path(id: String): String = "$path/${VisitsRepository.escaped(id)}"
    }
}

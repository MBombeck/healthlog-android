package dev.healthlog.android.repositories

import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomDefinitionCreate
import dev.healthlog.android.models.SymptomDefinitionList
import dev.healthlog.android.models.SymptomDefinitionPatch
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.models.SymptomEventPage
import dev.healthlog.android.models.SymptomEventPatch
import dev.healthlog.android.models.SymptomUsage
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** The symptoms a person notes. A new one goes through the outbox, a change and a deletion need the network, as on the web. */
class SymptomEventsRepository(
    private val api: APIClientProtocol,
    /** Null for the replay itself: what it sends is already in the queue. */
    private val outbox: OutboxQueue? = null,
) {
    /** Every occurrence filed under an episode, the newest first. */
    suspend fun events(episodeId: String): List<SymptomEvent> {
        val collected = LinkedHashMap<String, SymptomEvent>()
        var before: String? = null
        for (page in 0 until maxPages) {
            val query = listOfNotNull("episodeId" to episodeId, "limit" to pageLimit.toString(), before?.let { "to" to it })
            val answer = api.send(APIRequest.get<SymptomEventPage>(eventsPath, query = query))
            for (event in answer.events) collected.putIfAbsent(event.id, event)
            val oldest = answer.events.lastOrNull()?.occurredAt
            if (!answer.hasMore || oldest == null || oldest == before) break
            before = oldest
        }
        // The route narrows to the link already; a wider answer must never show the occurrence of another episode here.
        return collected.values.filter { it.episodeId == episodeId }
    }

    /** The last intensity of each symptom, from the newest occurrences. */
    suspend fun latestIntensities(): Map<String, Int> =
        SymptomUsage.latestIntensities(api.send(APIRequest.get<SymptomEventPage>(eventsPath, query = listOf("limit" to latestEventsLimit.toString()))).events)

    /** With the hidden ones: an old occurrence still needs its name. */
    suspend fun definitions(): List<SymptomDefinition> =
        api.send(APIRequest.get<SymptomDefinitionList>(definitionsPath, query = listOf("includeHidden" to "true"))).definitions

    /** No outbox, like every change here: the new symptom is picked right away and needs the id of the server. */
    suspend fun createDefinition(body: SymptomDefinitionCreate): SymptomDefinition = api.send(APIRequest.post<SymptomDefinition, _>(definitionsPath, body))

    suspend fun updateDefinition(id: String, patch: SymptomDefinitionPatch) {
        api.send(APIRequest.patch<SymptomDefinition, _>("$definitionsPath/$id", patch))
    }

    /** Deletes the symptom and every occurrence of it; hiding is a change. */
    suspend fun deleteDefinition(id: String) {
        api.send(
            APIRequest<EmptyResponse>(
                method = HTTPMethod.delete, path = "$definitionsPath/$id", query = listOf("purge" to "true"), idempotencyKey = IdempotencyKey(),
            ),
        )
    }

    suspend fun create(body: SymptomEventCreate): SymptomEvent {
        val key = IdempotencyKey()
        val send: suspend () -> SymptomEvent = { api.send(APIRequest.post<SymptomEvent, _>(eventsPath, body, idempotencyKey = key)) }
        val outbox = outbox ?: return send()
        val payload = OutboxQueue.Payloads.encode(IllnessOutboxPayloads.CreateSymptomEvent(body))
        return outbox.writeAhead(OutboxQueue.Operation(kind = OutboxKind.createSymptomEvent, payload = payload, idempotencyKey = key.raw), send = send)
    }

    suspend fun replayCreate(body: SymptomEventCreate, idempotencyKey: String) {
        api.send(APIRequest.post<SymptomEvent, _>(eventsPath, body, idempotencyKey = IdempotencyKey(idempotencyKey)))
    }

    /** What came of noting several at once. */
    data class BatchOutcome(
        /** On the server or in the outbox, in the order sent. */
        val saved: List<String> = emptyList(),
        val queued: Int = 0,
        /** The refusal that stopped the run; what comes after it was not sent. */
        val failure: Exception? = null,
    )

    /** One request for each, one after the other. */
    suspend fun createAll(bodies: List<SymptomEventCreate>): BatchOutcome {
        var outcome = BatchOutcome()
        for (body in bodies) {
            try {
                create(body)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                if (outbox == null || !isQueued(error)) return outcome.copy(failure = error)
                outcome = outcome.copy(queued = outcome.queued + 1)
            }
            outcome = outcome.copy(saved = outcome.saved + body.definitionId)
        }
        return outcome
    }

    suspend fun update(id: String, patch: SymptomEventPatch): SymptomEvent = api.send(APIRequest.patch<SymptomEvent, _>("$eventsPath/$id", patch))

    suspend fun delete(id: String) {
        api.send(APIRequest.delete<EmptyResponse>("$eventsPath/$id"))
    }

    companion object {
        /** From here on the server files an occurrence under an episode. */
        const val minimumServerVersion = "1.43.4"
        internal const val eventsPath = "/api/symptoms/events"
        internal const val definitionsPath = "/api/symptoms/definitions"
        internal const val pageLimit = 500

        /** Five thousand occurrences of one episode. */
        internal const val maxPages = 10
        internal const val latestEventsLimit = 200

        /** Kept in the outbox, not refused. */
        fun isQueued(error: Throwable): Boolean = error is HLError && error.shouldPersistToOutbox

        /** The chosen episode did not run at that time. */
        fun isEpisodeNotOpen(error: Throwable): Boolean = error is HLError.Server && error.status == 422 && error.code == "symptoms.episode.notOpen"

        /** No further symptom of one's own can be shown. */
        fun isDefinitionLimit(error: Throwable): Boolean = error is HLError.Server && error.code == "symptoms.definition.limitReached"

        fun isGone(error: Throwable): Boolean = error is HLError.Server && error.status == 404
    }
}

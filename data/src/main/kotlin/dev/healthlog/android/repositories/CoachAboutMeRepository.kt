package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachAboutMeAdoptResult
import dev.healthlog.android.models.CoachAboutMeAdoptWrite
import dev.healthlog.android.models.CoachAboutMeConflict
import dev.healthlog.android.models.CoachAboutMeDTO
import dev.healthlog.android.models.CoachAboutMeDismissWrite
import dev.healthlog.android.models.CoachAboutMeFieldChanges
import dev.healthlog.android.models.CoachAboutMeQuestionsResult
import dev.healthlog.android.models.CoachAboutMeWrite
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import kotlinx.serialization.json.JsonObject
import okio.ByteString.Companion.toByteString

/** What the coach knows about a person because they said so. */
class CoachAboutMeRepository(private val api: APIClientProtocol, private val outbox: OutboxQueue? = null) {
    /** Guards this page alone, unlike the token of the account. */
    @Volatile
    private var baseUpdatedAt: String? = null

    fun currentAboutMeToken(): String? = baseUpdatedAt

    suspend fun get(): CoachAboutMeDTO = api.send(APIRequest.get<CoachAboutMeDTO>(path)).also { baseUpdatedAt = it.updatedAt }

    /** All four fields. After a conflict once more with the new token: what stands in the form is what the person wants. */
    suspend fun update(write: CoachAboutMeWrite): CoachAboutMeDTO = withOptimisticConflictRetry(
        conflictCode = OptimisticConflictCode.aboutMe,
        token = baseUpdatedAt,
        write = { token -> put(OptimisticWriteBody(write, baseUpdatedAt = token)) },
        reread = { get().updatedAt },
    )

    /** Only what was changed, and no second try: a conflict comes back with the state of now. */
    suspend fun save(changes: CoachAboutMeFieldChanges): CoachAboutMeDTO = try {
        put(OptimisticWriteBody(changes, baseUpdatedAt = baseUpdatedAt))
    } catch (error: HLError) {
        if (!error.isOptimisticConflict(OptimisticConflictCode.aboutMe)) throw error
        throw CoachAboutMeConflict(fresh = get())
    }

    private suspend fun put(body: JsonObject): CoachAboutMeDTO =
        api.send(APIRequest.put<CoachAboutMeDTO, JsonObject>(path, body = body)).also { baseUpdatedAt = it.updatedAt }

    /** Writes an answer into the field it belongs to. Without a network it waits in the queue. */
    suspend fun adopt(write: CoachAboutMeAdoptWrite, idempotencyKey: IdempotencyKey = IdempotencyKey()): CoachAboutMeAdoptResult =
        writeAhead(OutboxKind.coachAboutMeAdopt, encodeJSON(OverviewPayloads.CoachAboutMeAdopt(write)), idempotencyKey) { sendAdopt(write, idempotencyKey) }

    suspend fun dismissQuestion(
        write: CoachAboutMeDismissWrite,
        idempotencyKey: IdempotencyKey = IdempotencyKey(),
    ): CoachAboutMeQuestionsResult {
        val payload = encodeJSON(OverviewPayloads.CoachAboutMeDismissQuestion(write))
        return writeAhead(OutboxKind.coachAboutMeDismissQuestion, payload, idempotencyKey) { sendDismiss(write, idempotencyKey) }
    }

    suspend fun replayAdopt(write: CoachAboutMeAdoptWrite, idempotencyKey: String): CoachAboutMeAdoptResult =
        sendAdopt(write, IdempotencyKey(raw = idempotencyKey))

    suspend fun replayDismiss(write: CoachAboutMeDismissWrite, idempotencyKey: String): CoachAboutMeQuestionsResult =
        sendDismiss(write, IdempotencyKey(raw = idempotencyKey))

    private suspend fun sendAdopt(write: CoachAboutMeAdoptWrite, key: IdempotencyKey): CoachAboutMeAdoptResult =
        api.send(APIRequest.post<CoachAboutMeAdoptResult, CoachAboutMeAdoptWrite>("/api/coach/about-me/adopt", body = write, idempotencyKey = key))

    private suspend fun sendDismiss(write: CoachAboutMeDismissWrite, key: IdempotencyKey): CoachAboutMeQuestionsResult = api.send(
        APIRequest.deleteWithBody<CoachAboutMeQuestionsResult, CoachAboutMeDismissWrite>("/api/coach/about-me/questions", body = write, idempotencyKey = key),
    )

    private suspend fun <Result> writeAhead(kind: OutboxKind, payload: ByteArray, key: IdempotencyKey, send: suspend () -> Result): Result {
        val outbox = outbox ?: return send()
        return outbox.writeAhead(OutboxQueue.Operation(kind = kind, payload = payload.toByteString(), idempotencyKey = key.raw)) { send() }
    }

    private companion object {
        const val path = "/api/coach/about-me"
    }
}

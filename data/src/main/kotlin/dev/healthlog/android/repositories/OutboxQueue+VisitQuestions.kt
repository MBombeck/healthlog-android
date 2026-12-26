package dev.healthlog.android.repositories

import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitQuestionEdit
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import java.util.UUID
import kotlinx.serialization.Serializable

// Questions for a visit in the outbox: one row per edit, sent one after another,
// so nothing another device wrote is overwritten.

/** What a waiting row about a question holds. Swift nests them in `OutboxQueue.Payloads`. */
object VisitQuestionPayloads {
    /** `POST /api/encounters/{visitId}/questions`. */
    @Serializable
    data class AddVisitQuestion(val visitId: String, val text: String, val done: Boolean? = null, val index: Int? = null)

    /** `PATCH /api/encounters/{visitId}/questions/{questionId}`. */
    @Serializable
    data class TickVisitQuestion(val visitId: String, val questionId: String, val done: Boolean)
}

/**
 * The outbox row of this edit. Null for a removal, which is sent at once or not
 * at all: the question then stays where it is.
 *
 * An addition names its visit, so the questions of one visit keep their order
 * when an earlier one has to wait.
 */
internal fun VisitQuestionEdit.operation(visit: String, key: IdempotencyKey): OutboxQueue.Operation? = when (this) {
    is VisitQuestionEdit.Add -> OutboxQueue.Operation(
        kind = OutboxKind.addVisitQuestion,
        payload = OutboxQueue.Payloads.encode(VisitQuestionPayloads.AddVisitQuestion(visitId = visit, text = text, done = done, index = index)),
        idempotencyKey = key.raw,
        clientEntityId = visit,
    )
    is VisitQuestionEdit.Tick -> OutboxQueue.Operation(
        kind = OutboxKind.tickVisitQuestion,
        payload = OutboxQueue.Payloads.encode(VisitQuestionPayloads.TickVisitQuestion(visitId = visit, questionId = id, done = done)),
        idempotencyKey = key.raw,
    )
    is VisitQuestionEdit.Remove -> null
}

/** The edit a stored row holds and the visit it belongs to. */
internal fun storedVisitQuestion(op: OutboxQueue.Operation): Pair<String, VisitQuestionEdit>? = when (op.kind) {
    OutboxKind.addVisitQuestion -> OutboxQueue.Payloads.decode<VisitQuestionPayloads.AddVisitQuestion>(op.payload)
        .let { it.visitId to VisitQuestionEdit.Add(text = it.text, done = it.done, index = it.index) }
    OutboxKind.tickVisitQuestion -> OutboxQueue.Payloads.decode<VisitQuestionPayloads.TickVisitQuestion>(op.payload)
        .let { it.visitId to VisitQuestionEdit.Tick(id = it.questionId, done = it.done) }
    else -> null
}

/** An edit of a visit's questions that so far stands on this phone alone. */
data class UnsentVisitQuestion(
    /** The outbox row. */
    val id: UUID,
    val edit: VisitQuestionEdit,
    /** Its answer never came, so the server may hold it already. */
    val mayHaveArrived: Boolean,
    /** The server refused it, or it waited too long: it goes out again only when the person says so. */
    val isSetAside: Boolean,
) {
    /** Whether [in], read from the server, already shows this addition. */
    fun hasArrived(`in`: List<VisitQuestion>): Boolean = mayHaveArrived && edit is VisitQuestionEdit.Add && `in`.any { it.text == edit.text }
}

/** What waits or was set aside for the questions of one visit, the oldest first. A row whose first send is running is left out: its caller shows it. */
internal suspend fun OutboxQueue.unsentQuestions(ofVisit: String): List<UnsentVisitQuestion> {
    val user = currentOwnerProvider()
    suspend fun unsent(op: OutboxQueue.Operation, isSetAside: Boolean): UnsentVisitQuestion? {
        if (isSending(op.id) || !op.belongs(to = user)) return null
        val (visit, edit) = tryOrNull { storedVisitQuestion(op) } ?: return null
        if (visit != ofVisit) return null
        return UnsentVisitQuestion(
            id = op.id,
            edit = edit,
            mayHaveArrived = OutboxReplayService.unconfirmedSince(op.lastError) != null,
            isSetAside = isSetAside || op.holdReason(OutboxReplayService.defaultMaxAttempts) != null,
        )
    }
    return snapshot().mapNotNull { unsent(it, isSetAside = false) } + deadLetteredOperations().mapNotNull { unsent(it, isSetAside = true) }
}

/**
 * The key the server has to list before this row may go out. The person can
 * change to a server that has not got the feature, or the server can go back a
 * version, while the row waits.
 */
internal val OutboxQueue.Operation.requiredFeature: ServerFeatureKey?
    get() = when (kind) {
        OutboxKind.addVisitQuestion, OutboxKind.tickVisitQuestion -> ServerFeatureKey.encounterQuestions
        else -> null
    }

/** Sends a kept edit under the key of its first send. The visit's page reads the list again once the row is gone. */
internal suspend fun OutboxReplayService.dispatchVisitQuestion(op: OutboxQueue.Operation) {
    val repo = visitsRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: visitsRepo unwired")
    val stored = try {
        storedVisitQuestion(op)
    } catch (error: IllegalArgumentException) {
        throw OutboxReplayService.UndecodablePayload(error.toString())
    }
    val (visit, edit) = stored ?: return
    repo.replayQuestion(edit, visit = visit, idempotencyKey = op.idempotencyKey)
}

// omitted: createMedicationSideEffect in requiredFeature: its taxonomy comes with the page of the side effects

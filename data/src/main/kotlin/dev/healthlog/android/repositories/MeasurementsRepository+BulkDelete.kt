package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.isSyntheticServerRowID
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
data class BulkDeleteResponse(val deleted: Int)

@Serializable
data class RestoreResponse(val restored: Int)

@Serializable
data class RestoreRequest(val ids: List<String>)

/** The most the server takes at once. */
val MeasurementsRepository.Companion.bulkDeleteMaxIDsPerBatch: Int
    get() = 200

/**
 * Deletes [requested], 200 at a time. When one of the requests has to wait, the
 * ones behind it wait with it, all of them or none: a part of the readings must
 * not vanish later while the page shows them again. Answers how many the server
 * deleted.
 */
suspend fun MeasurementsRepository.bulkDelete(requested: List<String>): Int {
    val ids = requested.filter { !Measurement.isSyntheticServerRowID(it) }
    if (ids.isEmpty()) return 0
    val chunks = ids.chunked(MeasurementsRepository.bulkDeleteMaxIDsPerBatch)
    var deleted = 0
    for ((index, chunk) in chunks.withIndex()) {
        val key = IdempotencyKey()
        val op = bulkDeleteOperation(chunk, key)
        try {
            deleted += writes.writeAhead(op) { postBulkDelete(chunk, key) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val failure = if (error is HLError && error.shouldPersistToOutbox) queueUnsent(chunks.drop(index + 1), after = op.id, error) else error
            // What went before is deleted all the same.
            if (index > 0) invalidateAfterWriteAllKinds()
            throw failure
        }
    }
    invalidateAfterWriteAllKinds()
    return deleted
}

suspend fun MeasurementsRepository.replayBulkDelete(ids: List<String>, idempotencyKey: String): Int =
    postBulkDelete(ids, IdempotencyKey(idempotencyKey)).also { invalidateAfterWriteAllKinds() }

/**
 * Takes a delete back. Half of a blood pressure brings the other half and the
 * pulse along. Does not wait in the outbox: the page says that it failed, and
 * the reading stays deleted.
 */
suspend fun MeasurementsRepository.restore(ids: List<String>): Int {
    val rows = ids.filter { !Measurement.isSyntheticServerRowID(it) }
    if (rows.isEmpty()) return 0
    require(rows.size <= MeasurementsRepository.bulkDeleteMaxIDsPerBatch) { "measurement restore capped at 200" }
    val restored = api.send(APIRequest.post<RestoreResponse, _>("/api/measurements/restore", RestoreRequest(rows))).restored
    invalidateAfterWriteAllKinds()
    return restored
}

// MARK: - Private

private suspend fun MeasurementsRepository.postBulkDelete(ids: List<String>, idempotencyKey: IdempotencyKey): Int = api.send(
    APIRequest.post<BulkDeleteResponse, _>(
        "/api/measurements/bulk-delete", MeasurementOutboxPayloads.BulkDeleteMeasurements(ids), idempotencyKey = idempotencyKey,
    ),
).deleted

/** What the caller hears. When one cannot be stored, everything this call has queued is taken back. */
private suspend fun MeasurementsRepository.queueUnsent(unsent: List<List<String>>, after: UUID, error: HLError): HLError {
    val queued = mutableListOf(after)
    return try {
        for (chunk in unsent) {
            val op = bulkDeleteOperation(chunk, IdempotencyKey())
            writes.enqueue(op)
            queued += op.id
        }
        error
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        HLLog.outbox.error("Outbox enqueue failed: ${failure.javaClass.simpleName}")
        queued.forEach { id -> tryOrNull { writes.remove(id) } }
        HLError.NotPersisted(error.logLabel)
    }
}

private fun bulkDeleteOperation(ids: List<String>, idempotencyKey: IdempotencyKey) = OutboxQueue.Operation(
    kind = OutboxKind.bulkDeleteMeasurements,
    payload = OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.BulkDeleteMeasurements(ids)),
    idempotencyKey = idempotencyKey.raw,
)
// inlined: enqueueUnsent: `queueUnsent`

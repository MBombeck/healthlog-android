package dev.healthlog.android.repositories

import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.withContext

// A reading taken without a connection stands in the list under an id only this
// phone knows. Deleting it takes the waiting row back, editing it rewrites that
// row. When it is on its way right now, the delete or the edit waits behind it
// and goes to the id the server gave it.

internal suspend fun MeasurementsRepository.deleteProvisional(localID: String) {
    when (writes.withdrawPending(acceptingMaybeLanded = false) { isCreate(it, of = localID) }) {
        is PendingWithdrawal.Withdrawn -> Unit
        is PendingWithdrawal.GoingOut -> {
            val payload = OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.DeleteMeasurement(localID))
            writes.enqueueDependent(OutboxQueue.Operation(kind = OutboxKind.deleteMeasurement, payload = payload), on = localID)
        }
        // It landed meanwhile, or it never got anywhere and there is nothing to delete.
        is PendingWithdrawal.Absent -> writes.landedServerID(forEntity = localID)?.let { delete(id = it) }
    }
}

/** Answers with the reading as it stands now. */
internal suspend fun MeasurementsRepository.updateProvisional(localID: String, patch: MeasurementPatch, kind: MetricKind): Measurement {
    val outcome = writes.rewritePending({ isCreate(it, of = localID) }) { op ->
        waitingReading(op)?.let { OutboxQueue.Payloads.encode(it.applyingCreatePatch(patch)) }
    }
    return when (outcome) {
        is PendingRewrite.Rewritten -> OutboxQueue.Payloads.decode<Measurement>(outcome.payload)
        is PendingRewrite.Absent -> {
            val serverID = writes.landedServerID(forEntity = localID)
                ?: throw HLError.Server(status = 404, code = "measurement.notFound", message = "Not a stored measurement")
            update(id = serverID, patch = patch, kind = kind, diastolicId = writes.landedDiastolicID(localID))
        }
        is PendingRewrite.GoingOut -> {
            val payload = MeasurementOutboxPayloads.UpdateMeasurement(
                id = localID, patch = patch, kind = kind, diastolicId = writes.landedDiastolicID(localID), diastolicValue = patch.diastolic, glucoseContext = patch.glucoseContext,
            )
            writes.enqueueDependent(
                OutboxQueue.Operation(kind = OutboxKind.updateMeasurement, payload = OutboxQueue.Payloads.encode(payload)), on = localID,
            )
            val original = writes.snapshot().firstOrNull { isCreate(it, of = localID) }?.let(::waitingReading) ?: throw HLError.Offline
            original.applyingCreatePatch(patch)
        }
    }
}

/** Takes back a delete that has not left the phone. */
suspend fun MeasurementsRepository.withdrawQueuedDelete(ids: List<String>): PendingWithdrawal = writes.withdrawPending { op ->
    when (op.kind) {
        OutboxKind.deleteMeasurement ->
            tryOrNull { OutboxQueue.Payloads.decode<MeasurementOutboxPayloads.DeleteMeasurement>(op.payload) }?.let { listOf(it.id) == ids } ?: false
        OutboxKind.bulkDeleteMeasurements ->
            tryOrNull { OutboxQueue.Payloads.decode<MeasurementOutboxPayloads.BulkDeleteMeasurements>(op.payload) }
                ?.let { it.ids.toSet() == ids.toSet() } ?: false
        else -> false
    }
}

/** The id the server gave the lower value of a reading this phone had named [localID]. */
internal suspend fun OutboxQueue.landedDiastolicID(localID: String): String? = landedServerID(forEntity = diastolicKey(localID))

/** Where the id of the lower value stands. The reading itself goes by that of the upper one. */
private fun diastolicKey(localID: String): String = "$localID/diastolic"

/**
 * A blood pressure is two rows on the server. The correction that waits for it
 * learns both ids: iOS 1.7 hands on the one of the upper value alone, and the
 * corrected lower one is never written.
 */
internal suspend fun OutboxQueue.diastolicLanded(localID: String, upperID: String, serverID: String?) = withContext(isolation) {
    if (serverID == null) return@withContext
    landedEntityIDs[diastolicKey(localID)] = serverID
    // A correction in the same pass names the reading as the server does already.
    landedEntityIDs[diastolicKey(upperID)] = serverID
    for (op in snapshot().filter { it.kind == OutboxKind.updateMeasurement && !it.delivered }) {
        val change = tryOrNull { OutboxQueue.Payloads.decode<MeasurementOutboxPayloads.UpdateMeasurement>(op.payload) } ?: continue
        if (change.id == localID && change.diastolicId == null) {
            tryOrNull { resolvedStore().replacePayload(op.id, OutboxQueue.Payloads.encode(change.copy(diastolicId = serverID))) }
        }
    }
}

private fun isCreate(op: OutboxQueue.Operation, of: String): Boolean = op.kind == OutboxKind.createMeasurement && op.clientEntityId == of

private fun waitingReading(op: OutboxQueue.Operation): Measurement? = tryOrNull { OutboxQueue.Payloads.decode<Measurement>(op.payload) }

/** The reading after an edit: what the patch has wins, the rest stays. Also what the list shows of an edit that still waits. */
fun Measurement.applyingCreatePatch(patch: MeasurementPatch): Measurement {
    val current = value
    return copy(
        recordedAt = patch.measuredAt ?: recordedAt,
        value = when (current) {
            is MeasurementValue.BloodPressure ->
                MeasurementValue.BloodPressure(systolic = patch.value ?: current.systolic, diastolic = patch.diastolic ?: current.diastolic)
            is MeasurementValue.Scalar -> MeasurementValue.Scalar(patch.value ?: current.value)
        },
        note = if (patch.clearsNotes) null else patch.notes ?: note,
        glucoseContext = if (kind == MetricKind.glucose) patch.glucoseContext ?: glucoseContext else glucoseContext,
    )
}

/**
 * The server's answer to an edit, completed with what an answer may leave out:
 * the id of the lower half, without which the next edit would change the upper
 * row alone, and on a server before 1.48.0 the context the person just chose.
 */
fun Measurement.completed(after: Measurement, glucoseContext: GlucoseContext?): Measurement = copy(
    bloodPressureDiastolicId = bloodPressureDiastolicId ?: after.bloodPressureDiastolicId,
    glucoseContext = if (after.kind == MetricKind.glucose) glucoseContext else this.glucoseContext,
)

// omitted: diastolicRowID, /api/measurements/, /api/measurements: asked for a waiting edit of iOS 1.7.3 that never learned the id of the lower value; every edit here has carried it from the start
// inlined: refreshed: copy, in MeasurementsRepository+Writes.kt

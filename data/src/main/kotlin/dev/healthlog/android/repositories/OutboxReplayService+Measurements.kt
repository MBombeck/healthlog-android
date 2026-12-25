package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.HLError

// The readings, the targets and the journals of a medication, from
// `dispatchCreatePath`, `dispatchMeasurementsAndMood`, `dispatchUserPreferences`
// and `dispatchTherapyLog` of `OutboxReplayService.swift`.

/** The id the server gave a new reading. What waits for it goes there. */
internal suspend fun OutboxReplayService.dispatchMeasurements(op: OutboxQueue.Operation): String? {
    val measurementsRepo = measurementsRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: measurementsRepo unwired")
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.createMeasurement -> {
            val measurement = decode<Measurement>(op)
            val saved = measurementsRepo.replay(measurement, idempotencyKey = key)
            if (!OutboxQueue.isProvisionalEntityID(measurement.id)) return null
            idRemap[measurement.id] = saved.id
            outbox.diastolicLanded(measurement.id, upperID = saved.id, serverID = saved.bloodPressureDiastolicId)
            return saved.id
        }
        OutboxKind.updateMeasurement -> {
            val p = decode<MeasurementOutboxPayloads.UpdateMeasurement>(op)
            // The reading may have landed a moment ago, in this very pass.
            val diastolicId = p.diastolicId ?: outbox.landedDiastolicID(p.id)
            // Sent without its second row, the change would lose the lower value and still count as delivered. Set aside and told instead.
            if (p.kind == MetricKind.bloodPressure && p.diastolicValue != null && diastolicId == null) {
                throw HLError.Server(status = 409, code = "measurement.pairUnknown", message = "Diastolic row unknown")
            }
            measurementsRepo.replayUpdate(
                id = resolveEntityId(p.id, op), patch = p.patch, kind = p.kind, idempotencyKey = key,
                diastolicId = diastolicId,
                diastolicValue = p.diastolicValue, glucoseContext = p.glucoseContext,
            )
        }
        OutboxKind.deleteMeasurement -> {
            val p = decode<MeasurementOutboxPayloads.DeleteMeasurement>(op)
            measurementsRepo.replayDelete(id = resolveEntityId(p.id, op), idempotencyKey = key)
        }
        OutboxKind.bulkDeleteMeasurements -> {
            val p = decode<MeasurementOutboxPayloads.BulkDeleteMeasurements>(op)
            measurementsRepo.replayBulkDelete(ids = p.ids, idempotencyKey = key)
        }
        else -> Unit
    }
    return null
}

internal suspend fun OutboxReplayService.dispatchThresholds(op: OutboxQueue.Operation) {
    val userThresholdsRepo = userThresholdsRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: userThresholdsRepo unwired")
    val p = decode<ThresholdOutboxPayloads.UpdateThresholds>(op)
    userThresholdsRepo.replayUpdate(p.patch, idempotencyKey = op.idempotencyKey)
}

internal suspend fun OutboxReplayService.dispatchTherapyLog(op: OutboxQueue.Operation) {
    val therapyLogRepo = therapyLogRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: therapyLogRepo unwired")
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.createMedicationSideEffect -> {
            val p = decode<TherapyLogOutboxPayloads.CreateMedicationSideEffect>(op)
            therapyLogRepo.replayCreateSideEffect(p.medicationId, p.body, idempotencyKey = key)
        }
        OutboxKind.deleteMedicationSideEffect -> {
            val p = decode<TherapyLogOutboxPayloads.DeleteMedicationSideEffect>(op)
            therapyLogRepo.replayDeleteSideEffect(p.medicationId, p.logId, idempotencyKey = key)
        }
        OutboxKind.createMedicationInventory -> {
            val p = decode<TherapyLogOutboxPayloads.CreateMedicationInventory>(op)
            therapyLogRepo.replayCreateInventoryItem(p.medicationId, p.body, idempotencyKey = key)
        }
        OutboxKind.updateMedicationInventory -> {
            val p = decode<TherapyLogOutboxPayloads.UpdateMedicationInventory>(op)
            therapyLogRepo.replayUpdateInventoryItem(p.medicationId, p.itemId, p.patch, idempotencyKey = key)
        }
        OutboxKind.deleteMedicationInventory -> {
            val p = decode<TherapyLogOutboxPayloads.DeleteMedicationInventory>(op)
            therapyLogRepo.replayDeleteInventoryItem(p.medicationId, p.itemId, idempotencyKey = key)
        }
        else -> Unit
    }
}

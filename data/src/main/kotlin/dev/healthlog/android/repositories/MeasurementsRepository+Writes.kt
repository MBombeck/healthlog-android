package dev.healthlog.android.repositories

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MeasurementRecentLimits
import dev.healthlog.android.cache.MeasurementSeriesWindows
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.ExternalIDBatch
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementWireDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.isSyntheticServerRowID
import dev.healthlog.android.models.pairedBloodPressure
import dev.healthlog.android.models.toCreateDTOs
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Swift nests these in `OutboxQueue.Payloads`. */
object MeasurementOutboxPayloads {
    @Serializable
    data class UpdateMeasurement(
        val id: String,
        val patch: MeasurementPatch,
        val kind: MetricKind,
        val diastolicId: String? = null,
        /** The patch does not write it down. */
        val diastolicValue: Double? = null,
        val glucoseContext: GlucoseContext? = null,
    )

    @Serializable
    data class DeleteMeasurement(val id: String)

    @Serializable
    data class BulkDeleteMeasurements(val ids: List<String>)
}

/** A key of its own only for a write that belongs to another one: it stays the same however often the outbox sends it. */
suspend fun MeasurementsRepository.create(measurement: Measurement, idempotencyKey: IdempotencyKey = IdempotencyKey()): Measurement {
    // Under this a delete or an edit finds the waiting row before it was ever sent.
    val entity = measurement.id.takeIf { OutboxQueue.isProvisionalEntityID(it) }
    val op = OutboxQueue.Operation(
        kind = OutboxKind.createMeasurement,
        payload = OutboxQueue.Payloads.encode(measurement),
        idempotencyKey = idempotencyKey.raw,
        clientEntityId = entity,
    )
    val saved = writes.writeAhead(op) {
        postMeasurement(measurement, idempotencyKey).also { invalidateAfterWrite(measurement.kind) }
    }
    // What was queued meanwhile about this reading follows it.
    if (entity != null) {
        writes.diastolicLanded(entity, upperID = saved.id, serverID = saved.bloodPressureDiastolicId)
        tryOrNull { writes.applyEntityRemap(from = entity, to = saved.id) }
    }
    return saved
}

suspend fun MeasurementsRepository.replay(measurement: Measurement, idempotencyKey: String): Measurement =
    postMeasurement(measurement, IdempotencyKey(idempotencyKey)).also { invalidateAfterWrite(measurement.kind) }

suspend fun MeasurementsRepository.delete(id: String) {
    MeasurementsRepository.refuseSyntheticRowID(id)
    if (OutboxQueue.isProvisionalEntityID(id)) return deleteProvisional(id)
    val key = IdempotencyKey()
    val op = OutboxQueue.Operation(
        kind = OutboxKind.deleteMeasurement,
        payload = OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.DeleteMeasurement(id)),
        idempotencyKey = key.raw,
    )
    writes.writeAhead(op) {
        deleteRequest(id, key)
        forgetDeleted(listOf(id))
    }
}

/** A day or an hour the server summed up is no row, and a write on it could only ever fail. Answered as the server would. */
internal fun MeasurementsRepository.Companion.refuseSyntheticRowID(id: String) {
    if (Measurement.isSyntheticServerRowID(id)) {
        throw HLError.Server(status = 404, code = "measurement.syntheticId", message = "Not a stored measurement")
    }
}

suspend fun MeasurementsRepository.replayDelete(id: String, idempotencyKey: String) {
    deleteRequest(id, IdempotencyKey(idempotencyKey))
    forgetDeleted(listOf(id))
}

/** [diastolicId] is the other half of a blood pressure. With it both rows are written. */
suspend fun MeasurementsRepository.update(id: String, patch: MeasurementPatch, kind: MetricKind, diastolicId: String? = null): Measurement {
    MeasurementsRepository.refuseSyntheticRowID(id)
    if (OutboxQueue.isProvisionalEntityID(id)) return updateProvisional(id, patch, kind)
    val key = IdempotencyKey()
    val payload = MeasurementOutboxPayloads.UpdateMeasurement(
        id = id, patch = patch, kind = kind, diastolicId = diastolicId, diastolicValue = patch.diastolic, glucoseContext = patch.glucoseContext,
    )
    val op = OutboxQueue.Operation(kind = OutboxKind.updateMeasurement, payload = OutboxQueue.Payloads.encode(payload), idempotencyKey = key.raw)
    return writes.writeAhead(op) { patchRequest(id, patch, kind, diastolicId, key) }
}

/** The patch was stored without the diastolic half. It gets it back here. */
suspend fun MeasurementsRepository.replayUpdate(
    id: String,
    patch: MeasurementPatch,
    kind: MetricKind,
    idempotencyKey: String,
    diastolicId: String? = null,
    diastolicValue: Double? = null,
    glucoseContext: GlucoseContext? = null,
): Measurement {
    val hydrated = MeasurementPatch.of(
        value = patch.value,
        measuredAt = patch.measuredAt,
        notes = patch.notes,
        clearsNotes = patch.clearsNotes,
        diastolic = diastolicValue,
        glucoseContext = if (patch.sendsGlucoseContext) patch.glucoseContext else glucoseContext,
        sendsGlucoseContext = patch.sendsGlucoseContext,
    )
    return patchRequest(id, hydrated, kind, diastolicId, IdempotencyKey(idempotencyKey))
}

private suspend fun MeasurementsRepository.deleteRequest(id: String, idempotencyKey: IdempotencyKey) =
    api.sendVoid(APIRequest.delete<EmptyPayload>("/api/measurements/$id", idempotencyKey = idempotencyKey))

private suspend fun MeasurementsRepository.put(id: String, patch: MeasurementPatch, idempotencyKey: IdempotencyKey): MeasurementWireDTO =
    api.send(APIRequest.put<MeasurementWireDTO, _>("/api/measurements/$id", patch, idempotencyKey = idempotencyKey))

private suspend fun MeasurementsRepository.patchRequest(
    id: String,
    patch: MeasurementPatch,
    kind: MetricKind,
    diastolicId: String?,
    idempotencyKey: IdempotencyKey,
): Measurement {
    val dia = patch.diastolic
    if (kind == MetricKind.bloodPressure && dia != null && diastolicId != null) {
        // One key for both: they are two paths, and what landed once is not written again.
        val sysPatch = MeasurementPatch.of(value = patch.value, measuredAt = patch.measuredAt, notes = patch.notes, clearsNotes = patch.clearsNotes)
        // A note an older writer left on this half must not come back, so it is cleared here too.
        val diaPatch = MeasurementPatch.of(value = dia, measuredAt = patch.measuredAt, clearsNotes = patch.clearsNotes)
        val sysWire = put(id, sysPatch, idempotencyKey)
        val diaWire = put(diastolicId, diaPatch, idempotencyKey)
        invalidateAfterWrite(MetricKind.bloodPressure)
        return MeasurementWireDTO.pairedBloodPressure(systolic = sysWire, diastolic = diaWire)
    }
    val saved = put(id, patch, idempotencyKey).toDomain()
    invalidateAfterWrite(saved.kind)
    if (saved.kind != kind) invalidateAfterWrite(kind)
    return saved
}

/** For what was deleted in the health store. Twice is as good as once. */
suspend fun MeasurementsRepository.deleteByExternalIDs(ids: List<String>) {
    if (ids.isEmpty()) return
    api.sendVoid(APIRequest.deleteWithBody<EmptyPayload, _>("/api/measurements/by-external-ids", ExternalIDBatch(ids)))
    swr?.dropEntries(ids, from = keysOfAllKinds(), idField = "externalUUID")
}

/** Moves with every reading that was written, changed or deleted here. A page that stays on the screen reads again. */
object ReadingChanges {
    var count by mutableIntStateOf(0)
        internal set
}

/** Everything that shows a reading of this kind: every list, every window, the start page and whether there are any at all. */
internal suspend fun MeasurementsRepository.invalidateAfterWrite(kind: MetricKind) {
    swr?.invalidate(commonKeys() + MeasurementSeriesWindows.keys(kind) + MeasurementRecentLimits.kindScopedKeys(`for` = kind))
    ReadingChanges.count += 1
}

/** For a write that names only ids. */
internal suspend fun MeasurementsRepository.invalidateAfterWriteAllKinds() {
    swr?.invalidate(keysOfAllKinds())
    ReadingChanges.count += 1
}

/** Out of every stored list and chart. The figures counted from them are old. */
internal suspend fun MeasurementsRepository.forgetDeleted(ids: List<String>) {
    swr?.dropEntries(ids, from = keysOfAllKinds())
    ReadingChanges.count += 1
}

private fun MeasurementsRepository.keysOfAllKinds(): List<CacheKey> =
    commonKeys() + MetricKind.entries.flatMap { MeasurementSeriesWindows.keys(it) + MeasurementRecentLimits.kindScopedKeys(`for` = it) }

/** The day is that of the account, or the row would be another one than the start page reads. */
private fun MeasurementsRepository.commonKeys(): List<CacheKey> = MeasurementRecentLimits.recentPageKeys + listOf(
    CacheKey.MeasurementAvailability,
    CacheKey.DashboardSummary(day = MedicationDayKey.string(timeZone = profileTimeZone())),
    CacheKey.HealthScore,
)

private suspend fun MeasurementsRepository.postMeasurement(measurement: Measurement, idempotencyKey: IdempotencyKey): Measurement {
    val rows = measurement.toCreateDTOs()
    // No page offers such a kind. This is for one that would before it can be sent.
    if (rows.isEmpty()) throw HLError.Unknown(localized("measurement.error.notSerializable", displayName(measurement.kind)))
    // The server remembers an answer by key and path and never by the body, so each half has a key of its own.
    val wires = rows.mapIndexed { index, row ->
        api.send(APIRequest.post<MeasurementWireDTO, _>("/api/measurements", row, idempotencyKey = idempotencyKey.part(index)))
    }
    // The id the list will have: of a blood pressure the systolic one.
    if (measurement.kind == MetricKind.bloodPressure && wires.size == 2) {
        return measurement.copy(id = wires[0].id, bloodPressureDiastolicId = wires[1].id)
    }
    return measurement.copy(id = wires.last().id)
}

// inlined: kindScopedRecentKeys: `MeasurementRecentLimits.kindScopedKeys`
// inlined: refreshed: `copy`

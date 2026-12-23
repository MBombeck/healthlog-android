package dev.healthlog.android.repositories

import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationIntakeWireDTO
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import java.util.UUID

/** A dose at any time, planned or not, over the route of the one medication. */
suspend fun MedicationsRepository.logIntake(
    medicationId: String,
    scheduledFor: Instant?,
    takenAt: Instant?,
    skipped: Boolean,
    doseTaken: String? = null,
    injectionSite: InjectionSite? = null,
    forceSlotInstant: Instant? = null,
    extraDose: Boolean = false,
): MedicationIntake =
    logIntakeReturningSlot(medicationId, scheduledFor, takenAt, skipped, doseTaken, injectionSite, forceSlotInstant, extraDose).intake

/** The same with the slot the answer names. Which field carries the slot follows [DoseTakeRule]. */
suspend fun MedicationsRepository.logIntakeReturningSlot(
    medicationId: String,
    scheduledFor: Instant?,
    takenAt: Instant?,
    skipped: Boolean,
    doseTaken: String? = null,
    injectionSite: InjectionSite? = null,
    forceSlotInstant: Instant? = null,
    extraDose: Boolean = false,
    operationID: UUID = UUID.randomUUID(),
    idempotencyKey: IdempotencyKey = IdempotencyKey(),
): LoggedIntake {
    val fields = DoseTakeRule.singleRouteFields(scheduledFor, forceSlotInstant, takenAt, skipped, extraDose)
    val body = MedicationsRepository.MedicationIdIntakeBody(
        scheduledFor = fields.scheduledFor,
        takenAt = if (skipped) null else takenAt,
        skipped = skipped,
        idempotencyKey = idempotencyKey.raw,
        injectionSite = if (skipped) null else injectionSite?.serverRawValue,
        doseTaken = if (skipped) null else doseTaken?.trimmingWhitespacesAndNewlines()?.ifEmpty { null },
        forceSlotInstant = fields.forceSlotInstant,
        extraDose = if (fields.extraDose) true else null,
    )
    val op = OutboxQueue.Operation(
        id = operationID,
        kind = OutboxKind.logMedicationIntake,
        payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.LogMedicationIntake(medicationId, body)),
        idempotencyKey = idempotencyKey.raw,
    )
    val written = outbox.writeAhead(op) { postIdIntake(medicationId, body, idempotencyKey) }
    noteOwnSingleRouteDose(written, writeKey = idempotencyKey.raw)
    if (written.slot is IntakeAnsweredSlot.Slot && written.isResolved) {
        OwnDoseWrite.announce(
            OwnDoseWrite.dose(
                medicationId = written.intake.medicationId, sent = null, pin = null, answered = written.slot,
                skipped = written.intake.status == IntakeStatus.skipped,
            ),
        )
    }
    return written
}

/** Only a slot the server names is noted: an extra dose resolves none. */
private fun MedicationsRepository.noteOwnSingleRouteDose(written: LoggedIntake, writeKey: String) {
    val slot = written.slot as? IntakeAnsweredSlot.Slot ?: return
    if (!written.isResolved) return
    ownDoseLedger.record(
        ResolvedDose(
            medicationId = written.intake.medicationId,
            slotAt = slot.instant,
            takenAt = written.intake.takenAt,
            source = "ANDROID",
            intakeId = written.intake.id,
            outcome = if (written.intake.status == IntakeStatus.skipped) MedicationIntakeOutcome.skipped else MedicationIntakeOutcome.taken,
            origin = ResolvedDose.ownWriteOrigin,
            writeKey = writeKey,
        ),
    )
}

suspend fun MedicationsRepository.replayLogIntake(
    medicationId: String,
    body: MedicationsRepository.MedicationIdIntakeBody,
    idempotencyKey: String,
): MedicationIntake {
    val written = postIdIntake(medicationId, body, IdempotencyKey(idempotencyKey))
    noteOwnSingleRouteDose(written, writeKey = idempotencyKey)
    swr?.invalidate(MutationKind.MedicationIntakeChange.affectedKeys)
    return written.intake
}

private suspend fun MedicationsRepository.postIdIntake(
    medicationId: String,
    body: MedicationsRepository.MedicationIdIntakeBody,
    idempotencyKey: IdempotencyKey,
): LoggedIntake {
    val wire = api.send(
        APIRequest.post<MedicationIntakeWireDTO, _>("/api/medications/$medicationId/intake", body, idempotencyKey = idempotencyKey),
    )
    // The slot held a dose already. Nothing was written.
    wire.alreadyTakenError?.let { throw it }
    return LoggedIntake(intake = wire.toDomain(), slot = wire.slot)
}

data class LoggedIntake(val intake: MedicationIntake, val slot: IntakeAnsweredSlot) {
    internal val isResolved: Boolean
        get() = intake.status == IntakeStatus.taken || intake.status == IntakeStatus.skipped
}

package dev.healthlog.android.repositories

import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationIntakeWireDTO
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.repeatedDose
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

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
    byNameAlone: Boolean = false,
    /** The open dose it is most likely for, when nobody could be asked. Not sent: this phone stops asking for that one until the server has said. */
    likelySlot: Instant? = null,
    operationID: UUID = UUID.randomUUID(),
    idempotencyKey: IdempotencyKey = IdempotencyKey(),
    /** As in [recordFromReminderReturningReceipt]. */
    onPersisted: suspend () -> Unit = {},
): LoggedIntake {
    val fields = DoseTakeRule.singleRouteFields(scheduledFor, forceSlotInstant, takenAt, skipped, extraDose, byNameAlone)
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
        payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.LogMedicationIntake(medicationId, body, likelySlot = likelySlot)),
        idempotencyKey = idempotencyKey.raw,
    )
    val writeKey = idempotencyKey.raw
    // As for a dose by its slot: one that waits must not show as open, or it is taken again. iOS notes only one that landed.
    val written = try {
        outbox.writeAhead(
            op,
            onPersisted = {
                noteOwnWrite(medicationId, body.namedSlot ?: likelySlot, body.takenAt, skipped, writeKey, awaitsUpload = true)
                onPersisted()
            },
        ) { postIdIntake(medicationId, body, idempotencyKey) }
    } catch (already: MedicationAlreadyTaken) {
        noteTakenElsewhere(medicationId, body.namedSlot, already, writeKey)
        throw already
    } catch (error: HLError) {
        if (error.shouldPersistToOutbox) {
            // It waits, and resolves its slot while it does, like a dose by its slot.
            OwnDoseWrite.announce(
                OwnDoseWrite.dose(medicationId, sent = body.namedSlot ?: likelySlot, pin = null, answered = IntakeAnsweredSlot.Unstated, skipped = skipped),
            )
        } else {
            ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
        }
        throw error
    }
    noteOwnSingleRouteDose(written, body, writeKey)
    if (written.slot != IntakeAnsweredSlot.Unstated && written.isResolved) {
        OwnDoseWrite.announce(
            OwnDoseWrite.dose(
                medicationId = written.intake.medicationId, sent = null, pin = null, answered = written.slot,
                skipped = written.intake.status == IntakeStatus.skipped,
            ),
        )
    }
    return written
}

/** The slot a dose entered by hand names, none for an extra one. */
internal val MedicationsRepository.MedicationIdIntakeBody.namedSlot: Instant?
    get() = (forceSlotInstant ?: scheduledFor).takeIf { extraDose != true }

/** The slot the server names, or without a word the one the dose went out with. An extra dose resolves none. */
private fun MedicationsRepository.noteOwnSingleRouteDose(
    written: LoggedIntake,
    body: MedicationsRepository.MedicationIdIntakeBody,
    writeKey: String,
) {
    val slotAt = written.slot.resolved(sent = body.namedSlot).takeIf { written.isResolved }
    noteOwnWrite(
        medicationId = written.intake.medicationId,
        slotAt = slotAt,
        takenAt = written.intake.takenAt,
        skipped = written.intake.status == IntakeStatus.skipped,
        writeKey = writeKey,
        awaitsUpload = false,
        intakeId = written.intake.id,
    )
}

suspend fun MedicationsRepository.replayLogIntake(
    medicationId: String,
    body: MedicationsRepository.MedicationIdIntakeBody,
    idempotencyKey: String,
    /** See [lookAfterTheWait]. */
    looksFirst: Boolean = false,
    resent: ResentDose? = null,
): MedicationIntake {
    try {
        val landed = if (looksFirst) lookAfterTheWait(medicationId, body.namedSlot, body.takenAt, body.skipped, writeKey = idempotencyKey, resent) else null
        if (landed != null) {
            noteOwnWrite(medicationId, body.namedSlot, landed.takenAt, landed.skipped, idempotencyKey, awaitsUpload = false, intakeId = landed.id)
            return SeenIntake(landed.scheduledFor, landed.takenAt, landed.skipped).asIntake(landed.id, medicationId)
        }
        val written = postWaitingIntake(medicationId, body, IdempotencyKey(idempotencyKey), resent)
        noteOwnSingleRouteDose(written, body, writeKey = idempotencyKey)
        return written.intake
    } catch (already: MedicationAlreadyTaken) {
        noteTakenElsewhere(medicationId, body.namedSlot, already, writeKey = idempotencyKey)
        OwnDoseWrite.announce(OwnDoseWrite.dose(medicationId, sent = body.namedSlot, pin = null, answered = already.slot, skipped = false))
        throw already
    } finally {
        swr?.invalidate(MutationKind.MedicationIntakeChange.affectedKeys)
    }
}

/**
 * A dose that says neither its slot nor "extra" is matched by the server, which
 * may find another one: it answers with the time of that dose and stores nothing.
 * Less than a minute apart it is the same one. Otherwise only the person knows,
 * and "another one" goes out as an extra dose, which every server stores.
 */
private suspend fun MedicationsRepository.postWaitingIntake(
    medicationId: String,
    body: MedicationsRepository.MedicationIdIntakeBody,
    key: IdempotencyKey,
    resent: ResentDose?,
): LoggedIntake {
    val leavesItOpen = body.namedSlot == null && body.extraDose != true && !body.skipped
    // The server has answered the first key already and would only say the same again. The one in the body stays: it is the dose.
    suspend fun asAnotherOne() = sendIdIntake(medicationId, body.copy(extraDose = true), writeKey = key, requestKey = key.part(1))
    if (leavesItOpen && resent?.isConfirmed == true) return asAnotherOne()
    try {
        return postIdIntake(medicationId, body, key)
    } catch (already: MedicationAlreadyTaken) {
        val found = already.takenAt ?: throw already
        if (!leavesItOpen || body.takenAt == null) throw already
        val apart = abs(found.timeIntervalSince(body.takenAt))
        if (apart < MedicationsStore.repeatedDose) throw already
        // One this phone wrote was on its page when this one was entered. One of another day is no question either:
        // a server before 1.51 names the last dose of a plan every few days, which may be three days old.
        if (apart < anotherDay && ownTakes(medicationId, resent).none { SeenIntake.isSameMoment(it, found) }) throw DoseUnclear()
        return asAnotherOne()
    }
}

private suspend fun MedicationsRepository.postIdIntake(
    medicationId: String,
    body: MedicationsRepository.MedicationIdIntakeBody,
    idempotencyKey: IdempotencyKey,
): LoggedIntake = sendingOverSkip(medicationId, body.namedSlot, idempotencyKey) { sendIdIntake(medicationId, body, writeKey = idempotencyKey, requestKey = it) }

private suspend fun MedicationsRepository.sendIdIntake(
    medicationId: String,
    body: MedicationsRepository.MedicationIdIntakeBody,
    writeKey: IdempotencyKey,
    requestKey: IdempotencyKey,
): LoggedIntake {
    val pin = lookBeforeWriting(medicationId, body.namedSlot, body.takenAt, body.skipped, writeKey = writeKey.raw)
    val placed = if (pin == null) body else body.copy(forceSlotInstant = pin)
    val wire = api.send(
        APIRequest.post<MedicationIntakeWireDTO, _>("/api/medications/$medicationId/intake", asNamedByServer(placed), idempotencyKey = requestKey),
    )
    // The slot held a dose already. Nothing was written.
    wire.alreadyTakenError?.let { throw it.about(body.namedSlot, body.skipped) }
    val written = LoggedIntake(intake = wire.toDomain(), slot = wire.slot)
    if (body.skipped) {
        val receipt = ReminderIntakeReceipt(rowID = written.intake.id, syncVersion = written.intake.syncVersion, slot = written.slot)
        refuseStraySkip(medicationId, named = body.namedSlot, receipt, writeKey = writeKey.raw)
    }
    return written
}

data class LoggedIntake(val intake: MedicationIntake, val slot: IntakeAnsweredSlot) {
    internal val isResolved: Boolean
        get() = intake.status == IntakeStatus.taken || intake.status == IntakeStatus.skipped
}

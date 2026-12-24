package dev.healthlog.android.repositories

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import java.util.UUID
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** A dose taken or skipped without a row at hand: from a notification, a widget, or the list. Answers the id of the row. */
suspend fun MedicationsRepository.recordFromReminder(
    medicationId: String,
    scheduledFor: Instant,
    status: IntakeStatus,
    takenAt: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
    doseTaken: String? = null,
    forceSlotInstant: Instant? = null,
    operationID: UUID = UUID.randomUUID(),
    idempotencyKey: IdempotencyKey = IdempotencyKey(),
): String? = recordFromReminderReturningReceipt(
    medicationId, scheduledFor, status, takenAt, injectionSite, doseTaken, forceSlotInstant, operationID, idempotencyKey,
)?.rowID

/** The same with the version of the row, for the undo. */
suspend fun MedicationsRepository.recordFromReminderReturningReceipt(
    medicationId: String,
    scheduledFor: Instant,
    status: IntakeStatus,
    takenAt: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
    doseTaken: String? = null,
    forceSlotInstant: Instant? = null,
    operationID: UUID = UUID.randomUUID(),
    /** The caller may hold it: an undo names the row by it. */
    idempotencyKey: IdempotencyKey = IdempotencyKey(),
    aheadSlotPolicy: BulkAheadSlotPolicy = BulkAheadSlotPolicy.current,
    /** Runs once the dose is stored on this device, before it is sent. */
    onPersisted: suspend () -> Unit = {},
): ReminderIntakeReceipt? {
    if (status != IntakeStatus.taken && status != IntakeStatus.skipped) {
        throw HLError.Server(422, "medications.intake.status_not_writable", "Only taken or skipped reminder dispositions can be recorded.")
    }
    val isTaken = status == IntakeStatus.taken
    var pin = forceSlotInstant
    if (isTaken) {
        when (val route = aheadSlotPolicy.route(slot = scheduledFor, takenAt = takenAt, callerPin = forceSlotInstant)) {
            is BulkAheadSlotPolicy.Route.Bulk -> pin = route.pin
            is BulkAheadSlotPolicy.Route.SingleRouteExtraDose ->
                return recordExtraDoseFromReminder(medicationId, takenAt, injectionSite, doseTaken, operationID, idempotencyKey)
        }
    }
    val entry = MedicationsRepository.BulkIntakeEntry(
        medicationId = medicationId,
        scheduledFor = scheduledFor,
        takenAt = takenAt.takeIf { isTaken },
        skipped = !isTaken,
        idempotencyKey = idempotencyKey.raw,
        // A site, another dose and a pin belong to a dose that was taken.
        injectionSite = if (isTaken) injectionSite?.serverRawValue else null,
        doseTaken = if (isTaken) doseTaken?.trimmedNonEmpty else null,
        forceSlotInstant = pin.takeIf { isTaken },
    )
    val op = OutboxQueue.Operation(
        id = operationID,
        kind = OutboxKind.takeMedication,
        payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.ReminderIntake(entry)),
        idempotencyKey = idempotencyKey.raw,
    )
    // Stored, under way or landed, the dose counts as resolved everywhere: a slow request must not show it as open. Refused, it does not.
    try {
        val receipt = outbox.writeAhead(
            op,
            onPersisted = {
                noteOwnDose(entry, answered = IntakeAnsweredSlot.Unstated, writeKey = idempotencyKey.raw, awaitsUpload = true)
                onPersisted()
            },
        ) { postBulkIntakeInternal(listOf(entry), idempotencyKey) }
        val slot = receipt?.slot ?: IntakeAnsweredSlot.Unstated
        noteOwnDose(entry, answered = slot, writeKey = idempotencyKey.raw, awaitsUpload = false)
        OwnDoseWrite.announce(ownDose(entry, answered = slot))
        return receipt
    } catch (already: MedicationAlreadyTaken) {
        noteTakenElsewhere(entry.medicationId, entry.forceSlotInstant ?: entry.scheduledFor, already, writeKey = idempotencyKey.raw)
        throw already
    } catch (error: HLError) {
        if (error.shouldPersistToOutbox) {
            OwnDoseWrite.announce(ownDose(entry, answered = IntakeAnsweredSlot.Unstated))
        } else {
            ownDoseLedger.settleOwnWrite(writeKey = idempotencyKey.raw, landed = false)
        }
        throw error
    }
}

/** More than six hours ahead a dose is an extra one, and only the single route can say so. */
private suspend fun MedicationsRepository.recordExtraDoseFromReminder(
    medicationId: String,
    takenAt: Instant,
    injectionSite: InjectionSite?,
    doseTaken: String?,
    operationID: UUID,
    idempotencyKey: IdempotencyKey,
): ReminderIntakeReceipt {
    val logged = logIntakeReturningSlot(
        medicationId = medicationId,
        scheduledFor = null,
        takenAt = takenAt,
        skipped = false,
        doseTaken = doseTaken,
        injectionSite = injectionSite,
        extraDose = true,
        operationID = operationID,
        idempotencyKey = idempotencyKey,
    )
    // An older server says nothing. The dose went out without a slot, so it is on none.
    val slot = if (logged.slot == IntakeAnsweredSlot.Unstated) IntakeAnsweredSlot.NoSlot else logged.slot
    return ReminderIntakeReceipt(rowID = logged.intake.id, syncVersion = logged.intake.syncVersion, slot = slot)
}

private fun ownDose(entry: MedicationsRepository.BulkIntakeEntry, answered: IntakeAnsweredSlot): OwnDoseWrite.Dose? = OwnDoseWrite.dose(
    medicationId = entry.medicationId, sent = entry.scheduledFor, pin = entry.forceSlotInstant, answered = answered, skipped = entry.skipped,
)

private fun MedicationsRepository.noteOwnDose(
    entry: MedicationsRepository.BulkIntakeEntry,
    answered: IntakeAnsweredSlot,
    writeKey: String,
    awaitsUpload: Boolean,
) {
    val slotAt = answered.resolved(sent = entry.forceSlotInstant ?: entry.scheduledFor)
    noteOwnWrite(entry.medicationId, slotAt, entry.takenAt, entry.skipped, writeKey, awaitsUpload)
}

/**
 * Notes a dose of this device under the slot it answers. A write has one note:
 * what the answer says takes the place of what was noted when it went out, on
 * another slot or on none at all.
 */
internal fun MedicationsRepository.noteOwnWrite(
    medicationId: String,
    slotAt: Instant?,
    takenAt: Instant?,
    skipped: Boolean,
    writeKey: String,
    awaitsUpload: Boolean,
    intakeId: String? = null,
) {
    ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
    if (slotAt == null) return
    ownDoseLedger.record(
        ResolvedDose(
            medicationId = medicationId,
            slotAt = slotAt,
            takenAt = takenAt,
            // iOS writes "IOS" here. Read only on this device.
            source = "ANDROID",
            intakeId = intakeId,
            outcome = if (skipped) MedicationIntakeOutcome.skipped else MedicationIntakeOutcome.taken,
            origin = ResolvedDose.ownWriteOrigin,
            writeKey = writeKey,
            awaitsUpload = if (awaitsUpload) true else null,
        ),
    )
}

/** Somebody was first. The slot shows that dose from now on, not the write of this device and not an open one. */
internal fun MedicationsRepository.noteTakenElsewhere(medicationId: String, slotAt: Instant?, already: MedicationAlreadyTaken, writeKey: String) {
    ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
    if (slotAt == null) return
    ownDoseLedger.record(
        ResolvedDose(
            medicationId = medicationId,
            slotAt = slotAt,
            takenAt = already.takenAt,
            source = already.source,
            outcome = MedicationIntakeOutcome.taken,
        ),
    )
}

/** The outbox is done with a dose: landed it stays resolved, given up it is open again. */
fun MedicationsRepository.settleOwnDose(writeKey: String, landed: Boolean) = ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = landed)

/** An undo while the dose still waits. */
suspend fun MedicationsRepository.cancelQueuedReminderIntake(operationID: UUID) = outbox.remove(operationID)

suspend fun MedicationsRepository.replayReminderIntake(entry: MedicationsRepository.BulkIntakeEntry, idempotencyKey: String) {
    try {
        val receipt = postBulkIntakeInternal(listOf(entry), IdempotencyKey(idempotencyKey))
        correctQueuedOwnDose(entry, answered = receipt?.slot ?: IntakeAnsweredSlot.Unstated, writeKey = idempotencyKey)
    } catch (_: MedicationAlreadyTaken) {
        // Taken elsewhere while it waited. Nothing is left to do and nothing was lost.
    }
}

/** A waiting dose was noted on the slot it named. The answer has the last word. */
private fun MedicationsRepository.correctQueuedOwnDose(
    entry: MedicationsRepository.BulkIntakeEntry,
    answered: IntakeAnsweredSlot,
    writeKey: String,
) {
    val sent = entry.forceSlotInstant ?: entry.scheduledFor
    when (answered) {
        is IntakeAnsweredSlot.Unstated -> Unit
        is IntakeAnsweredSlot.NoSlot -> ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
        is IntakeAnsweredSlot.Slot -> {
            if (sent != null && abs(sent.timeIntervalSince(answered.instant)) < 1) return
            ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
            noteOwnDose(entry, answered, writeKey, awaitsUpload = false)
        }
    }
}

private suspend fun MedicationsRepository.postBulkIntakeInternal(
    entries: List<MedicationsRepository.BulkIntakeEntry>,
    idempotencyKey: IdempotencyKey,
): ReminderIntakeReceipt? {
    val response = api.send(
        APIRequest.post<BulkIntakeResponse, _>("/api/medications/intake/bulk", BulkIntakeBody(entries), idempotencyKey = idempotencyKey),
    )
    val first = response.entries.firstOrNull() ?: return null
    alreadyTaken(first)?.let { throw it }
    if (first.status == "skipped") {
        if (first.reason == MedicationAlreadyTaken.pinOccupiedReason) {
            throw MedicationAlreadyTaken(takenAt = first.takenAt?.let { IntakeAnsweredSlot.parse(it) }, source = first.takenVia)
        }
        // The server refused the entry. Sending it again would get the same answer.
        val notTracked = first.reason == HLError.medicationIntakeNotTrackedReason
        throw HLError.Server(422, if (notTracked) HLError.medicationIntakeNotTrackedCode else null, first.reason ?: "intake_rejected")
    }
    return ReminderIntakeReceipt(rowID = first.rowID, syncVersion = first.rowSyncVersion, slot = first.slot)
}

/** Swift: `MedicationAlreadyTaken.init?(entry:)`. */
private fun alreadyTaken(entry: BulkIntakeResponse.Entry): MedicationAlreadyTaken? {
    if (listOf(entry.status, entry.reason.orEmpty()).none { it.lowercase() in MedicationAlreadyTaken.markers }) return null
    return MedicationAlreadyTaken(takenAt = entry.takenAt?.let { IntakeAnsweredSlot.parse(it) }, source = entry.takenVia)
}

private val String.trimmedNonEmpty: String?
    get() = trimmingWhitespacesAndNewlines().ifEmpty { null }

@Serializable
private data class BulkIntakeBody(val entries: List<MedicationsRepository.BulkIntakeEntry>)

@Serializable
private data class BulkIntakeResponse(val entries: List<Entry>) {
    @Serializable(with = RowSerializer::class)
    data class Row(val id: String?, val syncVersion: Int?)

    @Serializable(with = EntrySerializer::class)
    data class Entry(
        val index: Int?,
        val status: String,
        val id: String?,
        val reason: String?,
        val intake: Row?,
        val takenAt: String?,
        val takenVia: String?,
        val syncVersion: Int?,
        val slot: IntakeAnsweredSlot,
    ) {
        /** The row that was written, or the first dose that was found. */
        val rowID: String?
            get() = id ?: intake?.id
        val rowSyncVersion: Int?
            get() = intake?.syncVersion ?: syncVersion
    }

    object RowSerializer : HandWrittenCodable<Row>("BulkIntakeResponse.Row") {
        override fun init(c: KeyedDecodingContainer) = Row(
            id = tryOrNull { c.decodeIfPresent<String>("id") },
            syncVersion = tryOrNull { c.decodeIfPresent<Int>("syncVersion") },
        )
    }

    object EntrySerializer : HandWrittenCodable<Entry>("BulkIntakeResponse.Entry") {
        override fun init(c: KeyedDecodingContainer) = Entry(
            index = tryOrNull { c.decodeIfPresent<Int>("index") },
            status = c.decode<String>("status"),
            id = tryOrNull { c.decodeIfPresent<String>("id") },
            reason = tryOrNull { c.decodeIfPresent<String>("reason") },
            intake = tryOrNull { c.decodeIfPresent("intake", RowSerializer) },
            takenAt = tryOrNull { c.decodeIfPresent<String>("takenAt") },
            takenVia = tryOrNull { c.decodeIfPresent<String>("takenVia") },
            syncVersion = tryOrNull { c.decodeIfPresent<Int>("syncVersion") },
            slot = IntakeAnsweredSlot.decode(from = c, forKey = "slotInstant"),
        )
    }
}

/** What a write from here left on the server. An undo sends it back. */
data class ReminderIntakeReceipt(
    val rowID: String?,
    val syncVersion: Int?,
    val slot: IntakeAnsweredSlot = IntakeAnsweredSlot.Unstated,
)

// omitted: appleHealth: doses of Apple Health's own medication list; Health Connect has none
// omitted: externalId: read by the sync of Apple Health's doses

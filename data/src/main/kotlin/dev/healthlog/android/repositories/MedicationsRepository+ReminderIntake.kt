package dev.healthlog.android.repositories

import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * A dose taken or skipped, by the slot it was planned for: from a notification,
 * a widget, a card or the history, with a row on the server or without. The one
 * way a planned dose is answered. Answers the id of the row.
 */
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
    if (!isTaken) requireNoKnownTake(medicationId, slotAt = scheduledFor)
    var pin = forceSlotInstant
    if (isTaken) {
        when (val route = aheadSlotPolicy.route(slot = scheduledFor, takenAt = takenAt, callerPin = forceSlotInstant)) {
            is BulkAheadSlotPolicy.Route.Bulk -> pin = route.pin
            is BulkAheadSlotPolicy.Route.SingleRouteExtraDose ->
                return recordExtraDoseFromReminder(medicationId, takenAt, injectionSite, doseTaken, operationID, idempotencyKey, onPersisted)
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
    onPersisted: suspend () -> Unit,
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
        onPersisted = onPersisted,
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
    // Without a slot a take is noted under its own moment: a plan counted from the last dose goes on from it.
    val at = slotAt ?: takenAt?.takeIf { !skipped } ?: return
    ownDoseLedger.record(
        ResolvedDose(
            medicationId = medicationId,
            slotAt = at,
            extra = if (slotAt == null) true else null,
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

/** Somebody was first. The slot of that dose shows it from now on, not the write of this device and not an open one. */
internal fun MedicationsRepository.noteTakenElsewhere(medicationId: String, sentFor: Instant?, already: MedicationAlreadyTaken, writeKey: String) {
    ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
    val slotAt = already.slot.resolved(sent = sentFor) ?: return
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

/** A correction met another dose: the slot is done, so no surface goes on offering it. */
internal suspend fun MedicationsRepository.noteTakeHeld(already: MedicationAlreadyTaken, medicationId: String, slotAt: Instant) {
    ownDoseLedger.record(
        ResolvedDose(
            medicationId = medicationId, slotAt = slotAt, takenAt = already.takenAt, source = already.source, outcome = MedicationIntakeOutcome.taken,
        ),
    )
    OwnDoseWrite.announce(OwnDoseWrite.Dose(medicationId = medicationId, slots = listOf(slotAt), taken = true))
}

/**
 * The doses that wait and the notes about them belong together. The process may
 * have ended between the two: then a dose that waits would show as open, and
 * one that landed as waiting for ever. Asked once, before anything is sent.
 */
suspend fun MedicationsRepository.reconcileOwnDoseNotes(owner: String?) {
    val rows = outbox.snapshot()
    val takes = rows.filter { it.kind in takeKinds && !it.delivered && it.ownerUserID == owner }
    val waiting = rows.leavingOutTakenBack().filter { it in takes }
    // One that is taken back must not stand as taken until its undo is through.
    (takes - waiting.toSet()).forEach { ownDoseLedger.settleOwnWrite(writeKey = it.idempotencyKey, landed = false) }
    val noted = ownDoseLedger.notes().mapNotNull { it.writeKey }.toSet()
    for (op in waiting.filter { it.idempotencyKey !in noted }) {
        tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.ReminderIntake>(op.payload).entry }
            ?.let { noteOwnDose(it, answered = IntakeAnsweredSlot.Unstated, writeKey = op.idempotencyKey, awaitsUpload = true) }
        tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.LogMedicationIntake>(op.payload) }
            ?.let { noteOwnWrite(it.medicationId, it.body.namedSlot ?: it.likelySlot, it.body.takenAt, it.body.skipped, op.idempotencyKey, awaitsUpload = true) }
    }
    val keys = waiting.map { it.idempotencyKey }.toSet()
    val without = ownDoseLedger.notes().filter { it.isAwaitingUpload && it.writeKey !in keys }.mapNotNull { it.writeKey }
    when (outbox.gap()) {
        OutboxGap.unknown -> Unit
        OutboxGap.landed -> without.forEach { settleOwnDose(writeKey = it, landed = true) }
        OutboxGap.lost -> if (owner != null) {
            without.forEach { settleOwnDose(writeKey = it, landed = false) }
            outbox.noteLostDoses(without.size, ownerUserID = owner)
        }
    }
}

/** The outbox is done with a dose: landed it stays resolved, given up it is open again. A key without a note changes nothing. */
suspend fun MedicationsRepository.settleOwnDose(
    writeKey: String,
    landed: Boolean,
    /** The take the write was to change into a skip. */
    replacedTake: SeenIntake? = null,
) {
    val noted = ownDoseLedger.notes().firstOrNull { it.writeKey == writeKey }
    ownDoseLedger.settleOwnWrite(writeKey = writeKey, landed = landed)
    if (noted == null || landed) return
    val standing = replacedTake?.let { MedicationAlreadyTaken(takenAt = it.takenAt, source = null) }
    OwnDoseWrite.onGivenUp?.invoke(OwnDoseWrite.Dose(medicationId = noted.medicationId, slots = listOfNotNull(noted.slotAt.takeIf { !noted.isExtra }), taken = noted.wasTaken), standing)
}

/**
 * iOS ends quietly when somebody was first. But whoever tapped "Taken" without a
 * connection has perhaps taken a second dose, and whoever skipped it should know
 * that it counts as taken: the pass hands it to the notifier.
 */
suspend fun MedicationsRepository.replayReminderIntake(
    entry: MedicationsRepository.BulkIntakeEntry,
    idempotencyKey: String,
    /** See [lookAfterTheWait]. */
    looksFirst: Boolean = false,
    resent: ResentDose? = null,
) {
    try {
        val slot = entry.forceSlotInstant ?: entry.scheduledFor
        if (looksFirst && lookAfterTheWait(entry.medicationId, slot, entry.takenAt, entry.skipped, writeKey = idempotencyKey, resent) != null) {
            return noteOwnDose(entry, answered = IntakeAnsweredSlot.Unstated, writeKey = idempotencyKey, awaitsUpload = false)
        }
        val receipt = postBulkIntakeInternal(listOf(entry), IdempotencyKey(idempotencyKey))
        // It was noted on the slot it named. The answer has the last word.
        noteOwnDose(entry, answered = receipt?.slot ?: IntakeAnsweredSlot.Unstated, writeKey = idempotencyKey, awaitsUpload = false)
    } catch (already: MedicationAlreadyTaken) {
        noteTakenElsewhere(entry.medicationId, entry.forceSlotInstant ?: entry.scheduledFor, already, writeKey = idempotencyKey)
        // The rows that still say "skipped" show that dose now, and nothing rings for it.
        OwnDoseWrite.announce(OwnDoseWrite.dose(entry.medicationId, sent = entry.scheduledFor, pin = null, answered = already.slot, skipped = false))
        throw already
    } finally {
        swr?.invalidate(MutationKind.MedicationIntakeChange.affectedKeys)
    }
}

/**
 * A server before 1.49 writes a dose over the one that holds the slot. There the
 * app looks first, as far back as the slot lies. The server of today refuses by
 * itself; one that has not said yet what it can do, as in the first moments
 * after a sign-in, is taken for an old one. When the history cannot be read
 * nothing is sent: without a connection the dose waits as any other.
 *
 * Nor does such a server always go to the slot a write names. The bulk route
 * files a dose by the time it was taken, a skip goes to the nearest dose of the
 * plan of today, and "extra" it does not know at all. So with another dose near
 * by, one that was taken is pinned to its slot, where that server refuses a
 * second one: the answer is the pin. A skip the plan has no place for any more
 * and an extra dose beside a plan are not sent, for they would replace that
 * other dose.
 */
internal suspend fun MedicationsRepository.lookBeforeWriting(
    medicationId: String,
    /** Null for a dose on none. */
    slot: Instant?,
    takenAt: Instant?,
    skipped: Boolean,
    writeKey: String,
): Instant? {
    if (serverKeepsTakesOverSkips) return null
    // Without a slot the time decides alone. A newer server keeps such a dose apart, so only one known to be old is asked about it.
    val around = slot ?: (takenAt ?: HLClock.now()).takeIf { capabilityDefaults.contains(KnownServerVersion.defaultsKey) } ?: return null
    var isBesideAnother = false
    val holder = currentRow(medicationId, around = around) {
        val distance = abs(it.scheduledFor.timeIntervalSince(around))
        val isRecorded = it.takenAt != null && !it.skipped && it.autoRecorded != true && it.idempotencyKey != writeKey
        if (isRecorded && distance < halfADay) isBesideAnother = true
        slot != null && isRecorded && distance < 60
    }
    if (holder != null) throw MedicationAlreadyTaken(holder.takenAt, source = holder.takenVia)
    if (!isBesideAnother) return null
    if (slot == null) {
        if (plannedTimes(medicationId).isEmpty()) return null
        throw IntakeWriteRefusal.onAnotherDose
    }
    if (skipped) {
        val local = slot.atZone(profileTimeZoneProvider())
        if (TimeOfDay(hour = local.hour, minute = local.minute) in plannedTimes(medicationId)) return null
        throw IntakeWriteRefusal.onAnotherDose
    }
    return slot.takeIf { takenAt == null || abs(takenAt.timeIntervalSince(slot)) >= 60 }
}

/** Seconds. The widest reach of a slot on the server is half its window. */
internal const val halfADay = 12.0 * 60 * 60

/** Empty for a medication taken as needed. */
private suspend fun MedicationsRepository.plannedTimes(medicationId: String): Set<TimeOfDay> =
    list().firstOrNull { it.id == medicationId && !it.asNeeded }?.schedule?.entries.orEmpty()
        .filter { it.cadence != Cadence.AsNeeded }.flatMap { it.effectiveTimes }.toSet()

/** The bulk and the single route answer `alreadyTaken` to a skip of a taken slot. */
internal val MedicationsRepository.serverKeepsTakesOverSkips: Boolean
    get() = MedicationCapabilities.isOpen(MedicationCapability.bulkAlreadyTaken, capabilityDefaults)

/**
 * For a skip the server looks only at the plan as it is today and takes the
 * nearest slot of that day. When the times were changed since, the skip of the
 * old eight o'clock dose lands at nine, on a dose nobody meant, and the one that
 * was tapped stays missed. So the answer is held against the question, and a
 * skip that lies elsewhere is taken back and told. Where somebody has taken the
 * dose of nine nothing was written, see [about]. By the row it could be written
 * where it belongs, but that is the way that erases a dose, see
 * [MedicationsRepository.record]. A dose that was taken stays wherever the
 * server counts it.
 */
internal suspend fun MedicationsRepository.refuseStraySkip(medicationId: String, named: Instant?, receipt: ReminderIntakeReceipt, writeKey: String) {
    val rowID = receipt.rowID
    if (named == null || rowID == null) return
    val landed = when (val slot = receipt.slot) {
        is IntakeAnsweredSlot.Slot -> slot.instant
        // On no slot it lies on the very moment it named.
        is IntakeAnsweredSlot.NoSlot -> return
        // An older server does not say.
        is IntakeAnsweredSlot.Unstated ->
            if (serverKeepsTakesOverSkips) return else tryOrNull { currentRow(medicationId, around = named) { it.id == rowID } }?.scheduledFor ?: return
    }
    if (abs(landed.timeIntervalSince(named)) < 60) return
    // The page showed that dose as skipped already: nothing has changed there.
    if (seenIntakes[rowID]?.skipped != true) {
        try {
            withContext(NonCancellable) {
                deleteIntake(medicationId, rowID, SeenIntake(landed, skipped = true), IntakeUndoPrecondition.of(receipt.syncVersion, writeKey))
            }
        } catch (error: HLError) {
            // It waits in the outbox, or somebody has put something else there since, which stands.
            HLLog.outbox.notice("a skip on another dose is not taken back yet: ${error.logLabel}")
        }
    }
    throw IntakeWriteRefusal.onAnotherDose
}

/**
 * What the person is told when the server found a dose. It may be another one
 * than the one that was tapped: that one is open as before and must not pass for
 * taken. For a skip see [refuseStraySkip]. A server before 1.51 files the take
 * of a plan every two to five days on the dose before, finds that one taken and
 * stores nothing. Less than a day apart it is the same dose: a server files one
 * taken early at the time it was taken.
 */
internal fun MedicationAlreadyTaken.about(named: Instant?, skipped: Boolean): Exception {
    val found = (slot as? IntakeAnsweredSlot.Slot)?.instant
    val isAnother = named != null && found != null && abs(found.timeIntervalSince(named)) >= if (skipped) 60.0 else anotherDay
    return if (isAnother) IntakeWriteRefusal.onAnotherDose else this
}

/** Seconds. The day the clocks go forward has an hour less. */
internal const val anotherDay = 23.0 * 60 * 60

private suspend fun MedicationsRepository.postBulkIntakeInternal(
    entries: List<MedicationsRepository.BulkIntakeEntry>,
    idempotencyKey: IdempotencyKey,
): ReminderIntakeReceipt? {
    val entry = entries.first()
    return sendingOverSkip(entry.medicationId, entry.forceSlotInstant ?: entry.scheduledFor, idempotencyKey) {
        sendBulkIntake(entries, writeKey = idempotencyKey, requestKey = it)
    }
}

private suspend fun MedicationsRepository.sendBulkIntake(
    entries: List<MedicationsRepository.BulkIntakeEntry>,
    writeKey: IdempotencyKey,
    requestKey: IdempotencyKey,
): ReminderIntakeReceipt? {
    val entry = entries.first()
    val pin = lookBeforeWriting(
        entry.medicationId, entry.forceSlotInstant ?: entry.scheduledFor, entry.takenAt, entry.skipped, writeKey = writeKey.raw,
    )
    val body = BulkIntakeBody((if (pin == null) entries else listOf(entry.copy(forceSlotInstant = pin)) + entries.drop(1)).map { asNamedByServer(it) })
    val response = api.send(
        APIRequest.post<BulkIntakeResponse, _>("/api/medications/intake/bulk", body, idempotencyKey = requestKey),
    )
    val first = response.entries.firstOrNull() ?: return null
    alreadyTaken(first)?.let { throw it.about(entry.scheduledFor, entry.skipped) }
    if (first.status == "skipped") {
        if (first.reason == MedicationAlreadyTaken.pinOccupiedReason) {
            // Without a time it is a skip that holds the slot, see [sendingOverSkip].
            val takenAt = first.takenAt?.let { IntakeAnsweredSlot.parse(it) }
                ?: throw HLError.Server(422, IntakeWriteRefusal.forceSlotOccupiedCode, MedicationAlreadyTaken.pinOccupiedReason)
            throw MedicationAlreadyTaken(takenAt = takenAt, source = first.takenVia, slot = first.slot)
        }
        // The server refused the entry. Sending it again would get the same answer.
        val code = when (first.reason) {
            HLError.medicationIntakeNotTrackedReason -> HLError.medicationIntakeNotTrackedCode
            HLError.intakeKeyReusedReason -> HLError.intakeKeyReusedCode
            else -> null
        }
        throw HLError.Server(422, code, first.reason ?: "intake_rejected")
    }
    val receipt = ReminderIntakeReceipt(rowID = first.rowID, syncVersion = first.rowSyncVersion, slot = first.slot)
    if (entry.skipped) refuseStraySkip(entry.medicationId, named = entry.scheduledFor, receipt, writeKey = writeKey.raw)
    return receipt
}

/** Swift: `MedicationAlreadyTaken.init?(entry:)`. */
private fun alreadyTaken(entry: BulkIntakeResponse.Entry): MedicationAlreadyTaken? {
    if (listOf(entry.status, entry.reason.orEmpty()).none { it.lowercase() in MedicationAlreadyTaken.markers }) return null
    return MedicationAlreadyTaken(takenAt = entry.takenAt?.let { IntakeAnsweredSlot.parse(it) }, source = entry.takenVia, slot = entry.slot)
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

// inlined: cancelQueuedReminderIntake: takeBack, which also finds a dose that was sent after all
// inlined: correctQueuedOwnDose: noteOwnWrite, a write has one note and the answer replaces it
// omitted: appleHealth: doses of Apple Health's own medication list; Health Connect has none
// omitted: externalId: read by the sync of Apple Health's doses
// inlined: isNotice: it is an error of its own here, so a caller asks for the type

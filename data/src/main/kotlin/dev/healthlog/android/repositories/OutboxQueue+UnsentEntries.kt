package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.util.UUID
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

// What was entered and is not on the server, entry by entry, and the two things
// a person can do with each: send it again, or discard it with a way back.

/** What "send again" says about a dose. Read by the outbox alone, the server never sees it. */
@Serializable
data class ResentDose(
    /** The person sent it again, so the server is asked first whether the dose was taken since. */
    val byHand: Boolean = false,
    /** They were told of another take near it and send it all the same. */
    val isConfirmed: Boolean = false,
    /** When the doses were taken that waited beside this one and went out before it. They are no later entry of the same dose. */
    val waitedWith: List<WireDate> = emptyList(),
)

internal val OutboxQueue.Operation.resent: ResentDose?
    get() = when (kind) {
        OutboxKind.takeMedication -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.ReminderIntake>(payload).resent }
        OutboxKind.logMedicationIntake -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.LogMedicationIntake>(payload).resent }
        else -> null
    }

private fun OutboxQueue.Operation.noting(resent: ResentDose): OutboxQueue.Operation = tryOrNull {
    when (kind) {
        OutboxKind.takeMedication -> OutboxQueue.Payloads.encode(OutboxQueue.Payloads.decode<OutboxQueue.Payloads.ReminderIntake>(payload).copy(resent = resent))
        OutboxKind.logMedicationIntake ->
            OutboxQueue.Payloads.encode(OutboxQueue.Payloads.decode<OutboxQueue.Payloads.LogMedicationIntake>(payload).copy(resent = resent))
        else -> null
    }
}?.let { copy(payload = it) } ?: this

/** Rows a person took out of the queue, as they stood. */
class DiscardedRows internal constructor(internal val rows: List<StoredRow>)

internal data class StoredRow(val op: OutboxQueue.Operation, val isSetAside: Boolean, /** Nothing sends it by itself. */ val isGivenUp: Boolean)

/** The rows of the account, the oldest first. One that is being sent is neither waiting nor given up. */
private suspend fun OutboxQueue.storedRows(): List<StoredRow> {
    val user = currentOwnerProvider()
    val live = snapshot().leavingOutTakenBack().map {
        val isHeld = it.holdReason(OutboxReplayService.defaultMaxAttempts) != null || DoseUnclear.isNoted(it.lastError)
        StoredRow(it, isSetAside = false, isGivenUp = isHeld && it.id !in liveSendIDs)
    }
    return (live + deadLetteredOperations().map { StoredRow(it, isSetAside = true, isGivenUp = true) })
        .filter { it.op.belongs(to = user) }.sortedBy { it.op.createdAt }
}

/** Why the row is not sent. The replay keeps its last note on it. */
internal val OutboxQueue.Operation.unsentReason: OutboxHoldReason
    get() {
        val note = lastError.orEmpty()
        val refused = refusedStatus.find(note)?.groupValues?.get(1)?.toInt()
        return when {
            "duplicate_timestamp" in note -> OutboxHoldReason.TimeTaken
            DoseUnclear.isNoted(note) -> OutboxHoldReason.TakenSince
            OutboxHoldReason.of(parkedMarker = note) != null -> OutboxHoldReason.of(parkedMarker = note)!!
            OutboxReplayService.unconfirmedSince(note) != null && kind !in resendSafeAtAnyAge -> OutboxHoldReason.UnconfirmedTooLong
            refused != null -> OutboxHoldReason.ServerRefused(refused)
            attempts > 0 -> OutboxHoldReason.RetryBudgetExhausted
            else -> OutboxHoldReason.Unsendable
        }
    }

private val refusedStatus = Regex("status=(4\\d\\d)")

/**
 * The entries nothing sends, the latest first. A change of one that is listed
 * stands in that entry and not beside it, and one the person deleted before it
 * was sent is gone.
 */
suspend fun OutboxQueue.unsentEntries(): List<UnsentEntry> = withContext(isolation) {
    val rows = storedRows()
    val givenUp = rows.filter { it.isGivenUp }
    val listed = givenUp.mapNotNull { it.op.ownProvisionalID }.toSet()
    val records = givenUp.mapNotNull { row ->
        if (row.op.changedRecordID in listed) return@mapNotNull null
        val own = row.op.ownProvisionalID
        val changes = if (own == null) emptyList() else rows.filter { it.op.changedRecordID == own }.map { it.op }
        if (changes.any { it.kind in OutboxReplayService.deleteKinds }) return@mapNotNull null
        val record = row.op.unsentRecord ?: return@mapNotNull null
        row.op to changes.fold(record) { entry, change -> change.correcting(entry) }.named(rows)
    }
    records.sortedByDescending { (op, record) -> record.at ?: op.createdAt }
        .map { (op, record) -> UnsentEntry(op.id, if (record.at == null) record.copy(at = op.createdAt) else record, op.unsentReason) }
}

/** The record a change or a deletion is about. A value of a marker names that too and is an entry of its own. */
private val OutboxQueue.Operation.changedRecordID: String?
    get() = if (kind in creatingKinds) null else targetKeys.firstOrNull()?.substringAfter(':')?.takeIf { OutboxQueue.isProvisionalEntityID(it) }

/** The name of a marker, a metric or an illness no server knows yet stands in the row that makes it. */
private fun UnsentRecord.named(rows: List<StoredRow>): UnsentRecord {
    val id = reference?.takeIf { name == null && OutboxQueue.isProvisionalEntityID(it) } ?: return this
    val owner = rows.firstOrNull { it.op.ownProvisionalID == id }?.op?.unsentRecord ?: return this
    val number = value as? UnsentRecord.Value.Number
    val unit = (owner.value as? UnsentRecord.Value.Words)?.text
    return copy(name = owner.name, value = if (number != null && number.unit == null) number.copy(unit = unit) else value)
}

/**
 * "Send again". The entry goes out as it was made, with its own time, and what
 * was changed on it goes along. So does a marker, a metric or an illness it
 * belongs to that was given up as well: the server takes no value without it.
 */
internal suspend fun OutboxQueue.resendUnsent(ids: Collection<UUID>, isConfirmed: Boolean) = withContext(isolation) {
    val rows = storedRows().filter { it.op.id !in replaySendIDs }
    val chosen = rows.filter { it.isGivenUp && it.op.id in ids }
    val owners = rows.filter { row -> row.isGivenUp && row !in chosen && row.op.ownProvisionalID.let { id -> id != null && chosen.any { it.op.waitsBehind(setOf(id)) } } }
    val takenTogether = chosen.filter { it.op.kind in takeKinds }.mapNotNull { it.op.intakeMark?.takenAt }
    val noted = mutableMapOf<UUID, OutboxQueue.Operation>()
    for (row in rows.filter { it.isGivenUp && it.op.kind in takeKinds }) {
        val before = row.op.resent ?: ResentDose()
        val others = takenTogether.filterNot { SeenIntake.isSameMoment(it, row.op.intakeMark?.takenAt) }
        val next = before.copy(waitedWith = (before.waitedWith + others).distinct()).let {
            if (row in chosen) it.copy(byHand = true, isConfirmed = it.isConfirmed || isConfirmed) else it
        }
        if (next == before) continue
        noted[row.op.id] = row.op.noting(next).also { resolvedStore().rewritePayload(it.id, it.payload) }
    }
    for (row in owners + chosen) {
        if (row in chosen && rows.any { it.op.isNewerWord(on = row.op) }) {
            // The same dose was entered anew and waits: that one is the person's last word.
            removeUnannounced(row.op.id)
            continue
        }
        if (row.op.takesNewKey) resolvedStore().renewKey(noted[row.op.id] ?: row.op)
        if (row.isSetAside) {
            resolvedStore().resubmit(row.op.id)
        } else {
            resolvedStore().setLastError(DoseUnclear.without(row.op.lastError), row.op.id)
            resolvedStore().rearm(row.op.id)
        }
    }
    broadcast()
}

/**
 * The server answers a key it has refused with the same refusal for a day and
 * does not look again. A refusal stored nothing, so a new key makes no second
 * entry. After a 409 the first send may still be at work, and a write that got
 * no answer may have landed: those keep theirs.
 */
private val OutboxQueue.Operation.takesNewKey: Boolean
    get() = when (val reason = unsentReason) {
        is OutboxHoldReason.TimeTaken -> true
        is OutboxHoldReason.ServerRefused -> reason.status != 409
        else -> false
    }

/** Whether this is a later take or skip of the dose [on] is about. */
private fun OutboxQueue.Operation.isNewerWord(on: OutboxQueue.Operation): Boolean =
    kind in takeKinds && id != on.id && createdAt > on.createdAt && doseOrderKeys.any { it in on.doseOrderKeys }

/** A take or skip has landed: an older one of the same dose that was set aside would only take it back. */
internal suspend fun OutboxQueue.dropGivenUpDoses(before: OutboxQueue.Operation) {
    if (before.kind !in takeKinds) return
    for (op in deadLetteredOperations()) {
        if (op.ownerUserID == (before.ownerUserID ?: currentOwnerProvider()) && before.isNewerWord(on = op)) tryOrNull { removeUnannounced(op.id) }
    }
}

/** Takes an entry out with everything written on it. Null when it is gone or on its way. */
internal suspend fun OutboxQueue.discardUnsent(id: UUID): DiscardedRows? = withContext(isolation) {
    val rows = storedRows()
    val row = rows.firstOrNull { it.op.id == id && it.isGivenUp } ?: return@withContext null
    val own = row.op.ownProvisionalID
    val gone = listOf(row) + if (own == null) emptyList() else rows.filter { it.op.depends(on = own) }
    if (gone.any { it.op.id in replaySendIDs || it.op.id in liveSendIDs }) return@withContext null
    // What was written on it goes first: alone it would name a record nobody knows.
    gone.asReversed().forEach { removeUnannounced(it.op.id) }
    HLLog.outbox.info("${gone.size} unsent row(s) discarded by hand")
    broadcast()
    DiscardedRows(gone)
}

internal suspend fun OutboxQueue.restoreUnsent(discarded: DiscardedRows) = withContext(isolation) {
    discarded.rows.forEach { resolvedStore().restore(it.op, it.isSetAside) }
    broadcast()
}

/** See [OutboxQueue.resendUnsent]. Then one pass, so it goes out now. [isConfirmed]: also past a take that was entered since. */
suspend fun OutboxReplayService.resendUnsent(ids: Collection<UUID>, isConfirmed: Boolean = false) {
    outbox.resendUnsent(ids, isConfirmed)
    medicationsRepo.reconcileOwnDoseNotes(currentUserProvider())
    runOnce()
}

/** A dose that is discarded is open again. */
suspend fun OutboxReplayService.discardUnsent(id: UUID): DiscardedRows? {
    val discarded = outbox.discardUnsent(id) ?: return null
    discarded.rows.forEach { settleOwnDose(it.op, landed = false) }
    return discarded
}

/** The way back: the rows stand as they stood, and still nothing sends them. */
suspend fun OutboxReplayService.restoreUnsent(discarded: DiscardedRows) {
    outbox.restoreUnsent(discarded)
    medicationsRepo.reconcileOwnDoseNotes(currentUserProvider())
}

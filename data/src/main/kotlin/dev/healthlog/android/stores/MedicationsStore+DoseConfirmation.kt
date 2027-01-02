package dev.healthlog.android.stores

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationDosePhaseTiming
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.ServerDoseState
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import dev.healthlog.android.widgetshared.ResolvedReminderPlan
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/**
 * What the pages may say about today's doses when the app opens. A dose may
 * have been taken elsewhere meanwhile, so an old state is shown without
 * "due" or "overdue" until the server answers. A struct that changes in Swift.
 */
data class DoseStateConfirmation(
    /** When it last matched the server. */
    val asOf: Instant? = null,
    /** Being checked: open doses are shown neutral. */
    val isPending: Boolean = false,
    internal val pendingSince: Instant? = null,
    /** `onIntakesDidChange` waits for the answer. */
    internal val heldEffects: Boolean = false,
    /** The timer of an earlier hold ends nothing. */
    internal val holdGeneration: Long = 0,
    /** No answer came. The doses can be marked, with the time they are from beside them. */
    val isStale: Boolean = false,
) {
    companion object {
        fun isCurrent(asOf: Instant?, now: Instant, window: Double): Boolean =
            asOf != null && now.timeIntervalSince(asOf) <= window && asOf <= now.addingTimeInterval(window)
    }
}

/** Seconds a state counts as right. */
internal val MedicationsStore.Companion.doseConfirmationWindow: Double
    get() = 120.0

/** Seconds the pages wait for the server at most. */
internal val MedicationsStore.Companion.doseConfirmationHoldCap: Double
    get() = 8.0

val MedicationsStore.isDoseStateUnconfirmed: Boolean
    get() = doseConfirmation.isPending

/** "As of 18:12", or null. With it a page shows no dose as due. */
val MedicationsStore.doseStateAsOfLabel: String?
    get() {
        val asOf = doseConfirmation.asOf.takeIf { doseConfirmation.isStale && !doseConfirmation.isPending } ?: return null
        return localized("med.doseState.asOf %@", HLTimeFormat.time(asOf, UserDefaults.standard))
    }

// MARK: Entry points

/** The app comes to the front, or its page does. */
suspend fun MedicationsStore.refreshDoseStateIfStale(now: Instant = HLClock.now()) {
    if (captureAuthenticatedSessionLease() == null) return
    // A slot reported open again proves the rows to be old, however recent they are.
    val reopened = foldResolvedDoseLedger(now)
    if (reopened) onIntakesDidChange?.invoke()
    val isCurrent = DoseStateConfirmation.isCurrent(doseConfirmation.asOf, now, MedicationsStore.doseConfirmationWindow)
    if (!hasDoseStateToConfirm || (!reopened && isCurrent)) return
    beginDoseHold(now)
    // Asked a moment ago: there is nothing to wait for.
    if (startForegroundRevalidation(now) == null) settleDoseHold(reason = "throttled")
}

internal val MedicationsStore.hasDoseStateToConfirm: Boolean
    get() = todayIntakes.isNotEmpty() || medications.isNotEmpty()

// MARK: The load's view of it

internal fun MedicationsStore.beginDoseHoldIfUnknown(now: Instant = HLClock.now()) {
    if (doseConfirmation.asOf == null && !doseConfirmation.isPending) beginDoseHold(now)
}

/** A stored row never replaces a newer state: writing the last answer to disk may still be under way. */
internal fun MedicationsStore.acceptsCachedTodayIntakes(cachedAt: Instant): Boolean = doseConfirmation.asOf?.let { cachedAt >= it } ?: true

/** Whether the row is recent enough to act on. */
internal fun MedicationsStore.noteCachedTodayIntakes(cachedAt: Instant, now: Instant = HLClock.now()): Boolean {
    doseConfirmation = doseConfirmation.copy(asOf = maxOf(doseConfirmation.asOf ?: cachedAt, cachedAt))
    if (DoseStateConfirmation.isCurrent(doseConfirmation.asOf, now, MedicationsStore.doseConfirmationWindow)) {
        doseConfirmation = doseConfirmation.copy(isStale = false)
        if (doseConfirmation.isPending) settleDoseHold(reason = "cache-current")
        return true
    }
    beginDoseHold(now)
    return false
}

/** [listAsOf] is the server's own moment, null from an older one. */
internal fun MedicationsStore.noteFreshTodayIntakes(now: Instant = HLClock.now(), listAsOf: Instant? = null) {
    doseConfirmation = doseConfirmation.copy(asOf = now, isStale = false, heldEffects = false)
    // The answer knows better than everything noted before the request left.
    resolvedDoseLedger.prune(recordedBefore = MedicationsStore.ledgerCutoff(now), listAsOf = listAsOf, listEnds = listEnds(now))
    if (doseConfirmation.isPending) settleDoseHold(reason = "fresh", now = now)
}

/** False when something changed here meanwhile. Such an answer confirms nothing. */
internal fun MedicationsStore.applyFreshTodayIntakes(
    value: List<MedicationIntake>,
    loadGeneration: Long,
    freshAt: Instant,
    listAsOf: Instant?,
    day: String,
): Boolean {
    val applied = applyTodayIntakes(
        value, loadGeneration, asOf = MedicationsStore.ledgerCutoff(freshAt), listAsOf = listAsOf, notify = false, day = day,
    )
    if (applied) noteFreshTodayIntakes(now = freshAt, listAsOf = listAsOf)
    return applied
}

/** Seconds a request may have been under way. What was noted in them the answer may not know. */
internal val MedicationsStore.Companion.ledgerFlightMargin: Double
    get() = 15.0

internal fun MedicationsStore.Companion.ledgerCutoff(freshAt: Instant): Instant = freshAt.addingTimeInterval(-ledgerFlightMargin)

/** Nothing came that could be used: the pages show what there is. */
internal suspend fun MedicationsStore.noteTodayIntakesStreamEnded() {
    if (doseConfirmation.isPending && currentCoroutineContext().isActive) settleDoseHold(reason = "stream-ended", answered = false)
}

/** False when something changed here since [loadGeneration], or while a dose is being taken back. */
internal fun MedicationsStore.applyTodayIntakes(
    value: List<MedicationIntake>,
    loadGeneration: Long,
    asOf: Instant?,
    listAsOf: Instant? = null,
    notify: Boolean,
    /** The day of the account the list is of. */
    day: String = accountDayKey,
): Boolean {
    if (mutationGeneration != loadGeneration || contract.takingBack.isNotEmpty()) return false
    keepDayBefore()
    contract.todayListDay = day
    contract.droppedTodayAnswer = false
    contract.todayListAsOf = listAsOf
    todayIntakes = MedicationsStore.foldingResolvedDoses(
        knownDoses(), into = value, asOf = asOf, listAsOf = listAsOf, reopenings = resolvedDoseLedger.reopenings(),
    )
    if (notify) onIntakesDidChange?.invoke() else doseConfirmation = doseConfirmation.copy(heldEffects = true)
    return true
}

internal fun MedicationsStore.resetDoseConfirmation() {
    contract.doseHold?.cancel()
    contract.doseHold = null
    contract.todayListAsOf = null
    contract.todayListDay = null
    contract.droppedTodayAnswer = false
    dayBefore = null
    contract.reopenedSlots = emptyList()
    contract.undoingWriteKeys = emptySet()
    contract.takingBack = emptySet()
    doseConfirmation = DoseStateConfirmation()
    forgetTodayRead()
}

// MARK: Hold

/** [reason] is a fixed word for the log. */
internal fun MedicationsStore.settleDoseHold(reason: String, answered: Boolean = reason != "cap", now: Instant = HLClock.now()) {
    contract.doseHold?.cancel()
    contract.doseHold = null
    val held = doseConfirmation
    val isCurrent = DoseStateConfirmation.isCurrent(held.asOf, now, MedicationsStore.doseConfirmationWindow)
    doseConfirmation = held.copy(isStale = !answered && !isCurrent, isPending = false, pendingSince = null, heldEffects = false)
    held.pendingSince?.let {
        HLLog.cache.notice("dose-state settled reason=$reason ms=${(now.timeIntervalSince(it) * 1000).toLong()}")
    }
    if (held.heldEffects) onIntakesDidChange?.invoke()
}

// MARK: Ledger

/** True when a taken or skipped row is open again. */
internal fun MedicationsStore.foldResolvedDoseLedger(now: Instant = HLClock.now()): Boolean {
    val reopenings = resolvedDoseLedger.reopenings()
    val before = todayIntakes
    val folded = MedicationsStore.foldingResolvedDoses(
        knownDoses(), into = before, asOf = doseConfirmation.asOf,
        listAsOf = contract.todayListAsOf, reopenings = reopenings, now = now,
    )
    if (folded == before) return false
    todayIntakes = folded
    return reopenings.isNotEmpty() && folded.zip(before).any { (new, old) ->
        new.status == IntakeStatus.pending && (old.status == IntakeStatus.taken || old.status == IntakeStatus.skipped)
    }
}

/** Doses resolved on this device, laid over the rows of the server. */
internal fun MedicationsStore.Companion.foldingResolvedDoses(
    ledger: List<ResolvedDose>,
    into: List<MedicationIntake>,
    asOf: Instant?,
    listAsOf: Instant? = null,
    reopenings: List<ResolvedDose> = emptyList(),
    now: Instant = HLClock.now(),
): List<MedicationIntake> {
    // One that still waits in the outbox counts however old it is.
    val entries = ledger.filter { !it.isReopened && it.speaks(after = asOf, listAsOf = listAsOf) }
    val reopened = reopenings.filter { it.isReopened && it.isNewer(than = asOf, listAsOf = listAsOf) }
    if (entries.isEmpty() && reopened.isEmpty()) return into
    return into.map { intake ->
        val names = { dose: ResolvedDose ->
            dose.medicationId == intake.medicationId &&
                (dose.intakeId == intake.id || abs(dose.slotAt.timeIntervalSince(intake.slot)) <= ResolvedReminderPlan.driftTolerance)
        }
        when (intake.status) {
            IntakeStatus.pending, IntakeStatus.snoozed, IntakeStatus.missed ->
                entries.lastOrNull(names)?.let { resolved(intake, by = it) } ?: intake
            IntakeStatus.taken, IntakeStatus.skipped ->
                if (reopened.any(names) && entries.none(names)) reopenedRow(intake, now) else intake
            IntakeStatus.unknown -> intake
        }
    }
}

private fun resolved(intake: MedicationIntake, by: ResolvedDose): MedicationIntake = MedicationIntake(
    id = intake.id,
    medicationId = intake.medicationId,
    scheduledAt = intake.scheduledAt,
    takenAt = if (by.wasTaken) by.takenAt ?: by.recordedAt else null,
    status = if (by.wasTaken) IntakeStatus.taken else IntakeStatus.skipped,
    takenVia = if (by.wasTaken) by.source else null,
    syncVersion = intake.syncVersion,
    idempotencyKey = intake.idempotencyKey,
    doseState = intake.doseState?.let {
        ServerDoseState(
            state = if (by.wasTaken) "taken" else "skipped", dueAt = it.dueAt, slotInstant = it.slotInstant, missedAfter = it.missedAfter,
        )
    },
)

/** Open again: no dose, no source, and no version of the row that is gone. */
internal fun MedicationsStore.Companion.reopenedRow(intake: MedicationIntake, now: Instant): MedicationIntake = MedicationIntake(
    id = intake.id,
    medicationId = intake.medicationId,
    scheduledAt = intake.scheduledAt,
    status = IntakeStatus.pending,
    doseState = intake.doseState?.let { state ->
        val word = when (state.phase(at = now)) {
            MedicationDosePhaseTiming.pending -> "upcoming"
            MedicationDosePhaseTiming.overdue -> "overdue"
            MedicationDosePhaseTiming.missed -> "missed"
            MedicationDosePhaseTiming.due, null -> if ((state.slotInstant ?: intake.scheduledAt) > now) "upcoming" else "due"
        }
        ServerDoseState(
            state = word, dueAt = state.dueAt, overdueSince = state.overdueSince,
            slotInstant = state.slotInstant, missedAfter = state.missedAfter,
        )
    },
)

internal fun MedicationsStore.forgetOwnWrite(writeKey: String?) {
    if (writeKey != null) resolvedDoseLedger.settleOwnWrite(writeKey = writeKey, landed = false)
}

/** A mark of a server row, noted for every surface of this device. Any other status takes it back. */
internal fun MedicationsStore.noteOwnMark(
    row: MedicationIntake,
    status: IntakeStatus,
    takenAt: Instant,
    writeKey: String,
    awaitsUpload: Boolean,
) {
    if (status != IntakeStatus.taken && status != IntakeStatus.skipped) {
        resolvedDoseLedger.removeOwnWrites(medicationId = row.medicationId, slotAt = row.slot)
        return
    }
    resolvedDoseLedger.record(
        ResolvedDose(
            medicationId = row.medicationId,
            slotAt = row.slot,
            takenAt = takenAt.takeIf { status == IntakeStatus.taken },
            source = "ANDROID",
            intakeId = row.id,
            outcome = if (status == IntakeStatus.taken) MedicationIntakeOutcome.taken else MedicationIntakeOutcome.skipped,
            origin = ResolvedDose.ownWriteOrigin,
            writeKey = writeKey,
            awaitsUpload = if (awaitsUpload) true else null,
        ),
    )
}

/** The server says that nothing changed since the last answer. That says nothing about today when the list is of another day. */
internal fun MedicationsStore.noteDoseStateConfirmedBySync(now: Instant = HLClock.now()) {
    if (captureAuthenticatedSessionLease() == null || hasListOfAnotherDay) return
    doseConfirmation = doseConfirmation.copy(asOf = now, isStale = false)
    if (doseConfirmation.isPending) settleDoseHold(reason = "sync-state", now = now)
}

/** The row of a slot somebody had taken before. */
internal fun MedicationsStore.Companion.alreadyTakenRow(original: MedicationIntake, already: MedicationAlreadyTaken): MedicationIntake =
    MedicationIntake(
        id = original.id,
        medicationId = original.medicationId,
        scheduledAt = original.scheduledAt,
        takenAt = already.takenAt ?: original.takenAt,
        status = IntakeStatus.taken,
        takenVia = already.source,
        syncVersion = original.syncVersion,
        idempotencyKey = original.idempotencyKey,
        doseState = original.doseState?.let {
            ServerDoseState(state = "taken", dueAt = it.dueAt, slotInstant = it.slotInstant, missedAfter = it.missedAfter)
        },
    )

// omitted: liveActivityIntakes: the Live Activity of iOS

package dev.healthlog.android.stores

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.repositories.IntakeUndoPrecondition
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.TakeBack
import dev.healthlog.android.repositories.UnansweredIntake
import dev.healthlog.android.repositories.historyPage
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.remember
import dev.healthlog.android.repositories.undo
import dev.healthlog.android.repositories.waitingMark
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.MedicationsStore.IntakeMarkUndo
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

private val canceled = WriteOutcome.Failed(HLError.Canceled)

/**
 * Puts a recorded dose right. The row says so at once and takes it back when the
 * server refuses. [shown] is the row as the page that asks shows it: what
 * another page or the form has read since is not what the person saw.
 */
suspend fun MedicationsStore.updateIntake(
    medicationId: String,
    eventId: String,
    patch: MedicationsRepository.IntakePatch,
    shown: SeenIntake,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    val optimisticSnapshot = optimisticallyApply(patch, toIntake = eventId)
    val slotBefore = optimisticSnapshot?.slot ?: shown.scheduledFor
    val edit = EditedDose.of(medicationId, eventId, slotAt = slotBefore, patch = patch)
    val writeKey = IdempotencyKey()
    return try {
        val updated = repo.updateIntake(medicationId, eventId, patch, shown, idempotencyKey = writeKey)
        sessionLease.requireCurrent()
        if (todayIntakes.any { it.id == eventId }) {
            bumpMutationGeneration()
            todayIntakes = todayIntakes.map { if (it.id == eventId) updated else it }
            swr?.let {
                writeTodayThrough(it)
                sessionLease.requireCurrent()
            }
        }
        if (edit != null) settleEdited(edit, writeKey = writeKey.raw, awaitsUpload = false) else settleMoved(updated, from = slotBefore)
        swr?.let {
            it.invalidate(intakeSiblingKeys)
            sessionLease.requireCurrent()
        }
        WriteOutcome.Success
    } catch (cancellation: CancellationException) {
        restoreIntakeSnapshot(optimisticSnapshot)
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) {
            restoreIntakeSnapshot(optimisticSnapshot)
            return canceled
        }
        // A skip of a dose that is another one by now.
        val already = failure as? MedicationAlreadyTaken
        val err = already?.notice ?: IntakeWriteRefusal.explained(failure.asHLError())
        error = err
        if (err.shouldPersistToOutbox) {
            // The outbox sends the same patch.
            if (edit != null) settleEdited(edit, writeKey = writeKey.raw, awaitsUpload = true)
            return WriteOutcome.Queued
        }
        settleRefusedEdit(edit, optimisticSnapshot, already)
        // The row holds something else than the page shows.
        if (err is HLError.WriteConflictUnresolved) readTodayAfterRefusal()
        WriteOutcome.Failed(err)
    }
}

/** Seconds: five years, as far back as the server goes. */
val MedicationsStore.Companion.takenAtMaxAge: Double
    get() = 5.0 * 365 * 24 * 60 * 60

internal fun takenAtOutOfRange(): HLError =
    HLError.Server(422, "medications.intake.taken_at.out_of_range", localized("med.intake.taken_at.out_of_range"))

/**
 * "I took it back then and forgot to say so": at its planned time.
 *
 * iOS writes both to the row. But a row the page shows as missed or skipped may
 * hold a dose by now, taken on another phone, and the server would replace it.
 * So an open dose is answered by its slot, late as it is, and the server refuses
 * when somebody was first. Only a dose the page shows as taken is changed where
 * it stands: that it was not taken after all is said about this very row.
 */
suspend fun MedicationsStore.markIntakeRetroactively(
    medicationId: String,
    eventId: String,
    status: IntakeStatus,
    scheduledAt: Instant,
    /** The row as the page shows it. It alone decides whether a skip takes back a dose or answers an open one. */
    shown: SeenIntake,
    now: Instant = HLClock.now(),
): WriteOutcome {
    val patch = when (status) {
        IntakeStatus.taken -> {
            val takenAt = minOf(scheduledAt, now)
            if (takenAt < now.addingTimeInterval(-MedicationsStore.takenAtMaxAge)) {
                val err = takenAtOutOfRange()
                error = err
                return WriteOutcome.Failed(err)
            }
            MedicationsRepository.IntakePatch(status = status.rawValue, takenAt = takenAt, skipped = false)
        }
        // The null clears the time of a dose that was taken before.
        IntakeStatus.skipped -> MedicationsRepository.IntakePatch(
            status = status.rawValue, takenAt = MedicationsRepository.PatchField.Null, skipped = true,
        )
        IntakeStatus.pending, IntakeStatus.snoozed -> MedicationsRepository.IntakePatch(
            status = status.rawValue, takenAt = MedicationsRepository.PatchField.Absent,
        )
        IntakeStatus.missed, IntakeStatus.unknown -> return rejectReadOnlyIntakeMutation()
    }
    // A medication kept as a record takes no new dose, so nobody else can take one, and only its rows can be put right.
    val isOnRecordOnly = medications.firstOrNull { it.id == medicationId }?.tracksIntake == false
    val correctsTheRow = isOnRecordOnly || when (status) {
        IntakeStatus.skipped -> shown.holdsTake
        IntakeStatus.taken -> false
        else -> true
    }
    if (correctsTheRow) return updateIntake(medicationId, eventId, patch, shown)
    return markPastSlot(medicationId, eventId, status, slot = scheduledAt, takenAt = minOf(scheduledAt, now), patch = patch)
}

/** [slot] is where the row of the history lies. The page changes its row by itself; one of today changes here. */
private suspend fun MedicationsStore.markPastSlot(
    medicationId: String,
    eventId: String,
    status: IntakeStatus,
    slot: Instant,
    takenAt: Instant,
    patch: MedicationsRepository.IntakePatch,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    (claimMark(eventId, status) as? MarkClaim.Settled)?.let { return it.outcome }
    var outcome: WriteOutcome? = null
    try {
        outcome = if (authenticatedEffectIsCurrent(sessionLease)) {
            writePastSlot(medicationId, eventId, status, slot, takenAt, patch, sessionLease)
        } else {
            canceled
        }
        return outcome
    } finally {
        endMark(eventId, outcome = outcome)
    }
}

private suspend fun MedicationsStore.writePastSlot(
    medicationId: String,
    eventId: String,
    status: IntakeStatus,
    slot: Instant,
    takenAt: Instant,
    patch: MedicationsRepository.IntakePatch,
    sessionLease: AuthenticatedSessionLease,
): WriteOutcome {
    val optimisticSnapshot = optimisticallyApply(patch, toIntake = eventId)
    val marked = SeenIntake(scheduledFor = slot, takenAt = takenAt.takeIf { status == IntakeStatus.taken }, skipped = status == IntakeStatus.skipped)
    val writeKey = IdempotencyKey()
    return try {
        val receipt = repo.recordFromReminderReturningReceipt(
            medicationId = medicationId, scheduledFor = slot, status = status, takenAt = takenAt, idempotencyKey = writeKey,
        )
        sessionLease.requireCurrent()
        // The plan may have changed since: then a dose taken is on another slot or on none, and this one is as it was.
        val isAnswered = MedicationsStore.answers(receipt?.slot, slot)
        if (isAnswered) repo.remember(receipt?.rowID ?: eventId, marked.copy(syncVersion = receipt?.syncVersion))
        if (optimisticSnapshot != null) {
            todayIntakes = todayIntakes.map {
                if (it.id != eventId) it else if (isAnswered) it.asSaved(receipt, writeKey) else optimisticSnapshot
            }
            if (!isAnswered) readTodayAfterDelete()
            swr?.let {
                writeTodayThrough(it)
                sessionLease.requireCurrent()
            }
        }
        swr?.let {
            it.invalidate(intakeSiblingKeys)
            sessionLease.requireCurrent()
        }
        WriteOutcome.Success
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) {
            restoreIntakeSnapshot(optimisticSnapshot)
            return canceled
        }
        val already = failure as? MedicationAlreadyTaken
        val err = already?.notice ?: IntakeWriteRefusal.explained(failure.asHLError())
        error = err
        if (err.shouldPersistToOutbox) {
            repo.remember(eventId, marked)
            return WriteOutcome.Queued
        }
        if (optimisticSnapshot != null) {
            settleRefusedMark(eventId, optimisticSnapshot, already)
        } else if (already != null) {
            readTodayAfterRefusal()
        }
        WriteOutcome.Failed(err)
    }
}

// MARK: - Slot pin / unpin

/** The dose belongs to this slot, whatever its time says. */
suspend fun MedicationsStore.pinIntakeToSlot(medicationId: String, eventId: String, slotInstant: Instant, shown: SeenIntake): WriteOutcome =
    updateIntake(
        medicationId, eventId,
        if (DoseTakeRule.isOnTheMinute(slotInstant, shown.takenAt)) {
            MedicationsRepository.IntakePatch(takenAt = MedicationsRepository.PatchField.Absent, scheduledFor = slotInstant)
        } else {
            MedicationsRepository.IntakePatch(
                takenAt = MedicationsRepository.PatchField.Absent, forceSlotInstant = MedicationsRepository.PatchField.Value(slotInstant),
            )
        },
        shown,
    )

suspend fun MedicationsStore.unpinIntake(medicationId: String, eventId: String, shown: SeenIntake): WriteOutcome = updateIntake(
    medicationId, eventId,
    MedicationsRepository.IntakePatch(
        takenAt = MedicationsRepository.PatchField.Absent, forceSlotInstant = MedicationsRepository.PatchField.Null,
    ),
    shown,
)

/** Removes the row only while it is what the page [shown] shows, see `MedicationsRepository.deleteIntake`. */
suspend fun MedicationsStore.deleteIntake(
    medicationId: String,
    eventId: String,
    shown: SeenIntake,
    expected: IntakeUndoPrecondition? = null,
    slotAt: Instant? = null,
    writeKey: String? = null,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    if (expected == null && writeKey == null) {
        // The row on the server is open still. Deleted, it would be made anew by the dose that goes out after it.
        val waiting = repo.waitingMark(medicationId, slotAt ?: shown.scheduledFor, writeKey = eventId)
        if (waiting != null && waiting.skipped == shown.skipped && SeenIntake.isSameMoment(waiting.takenAt, shown.takenAt)) {
            return takeBackWaiting(waiting, sessionLease)
        }
    }
    // The slot is read before the row leaves the list.
    val named = IntakeTakenBack(medicationId = medicationId, slotAt = slotAt, eventId = eventId, writeKey = writeKey)
    val takenBack = named.copy(slotAt = MedicationsStore.slot(of = named, `in` = todayIntakes))
    return try {
        takingBack { repo.deleteIntake(medicationId, eventId, shown, expected) }
        sessionLease.requireCurrent()
        finishIntakeTakenBack(takenBack, landed = true, sessionLease = sessionLease)
        WriteOutcome.Success
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        if (IntakeUndoPrecondition.isChangedSinceSeen(failure)) return settleChangedSinceSeenDelete(eventId, takenBack, sessionLease)
        if (IntakeUndoPrecondition.isInvalidPrecondition(failure)) {
            val notice = IntakeUndoPrecondition.invalidPreconditionNotice
            error = notice
            readTodayAfterRefusal()
            return WriteOutcome.Failed(notice)
        }
        val err = failure.asHLError()
        error = err
        if (!err.shouldPersistToOutbox) {
            readTodayAfterRefusal()
            return WriteOutcome.Failed(err)
        }
        // It waits in the outbox, and the dose leaves every surface now.
        finishIntakeTakenBack(takenBack, landed = false, sessionLease = sessionLease)
        WriteOutcome.Queued
    }
}

/** A dose that waits is withdrawn. On an open page its slot is open again at once, as after an undo of the tap. */
private suspend fun MedicationsStore.takeBackWaiting(mark: UnansweredIntake, sessionLease: AuthenticatedSessionLease): WriteOutcome {
    val row = mark.slotAt?.let { slot -> todayIntakes.firstOrNull { it.isSettled && it.isDose(of = mark.medicationId, at = slot) } }
    if (row != null) {
        undoOwnMark(mark, MedicationsStore.reopenedRow(row, HLClock.now()), sessionLease)
        return error?.takeIf { !it.shouldPersistToOutbox }?.let { WriteOutcome.Failed(it) } ?: WriteOutcome.Queued
    }
    return try {
        takingBack { repo.undo(mark) }
        finishIntakeTakenBack(IntakeTakenBack(mark.medicationId, slotAt = mark.slotAt, writeKey = mark.writeKey), landed = false, sessionLease = sessionLease)
        WriteOutcome.Queued
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        WriteOutcome.Failed(failure.asHLError().also { error = it })
    }
}

/** Everything that counts doses. */
internal val MedicationsStore.intakeSiblingKeys: List<CacheKey>
    get() = listOf(
        CacheKey.MedicationsList,
        CacheKey.MedicationsCompliance(days = MedicationsStore.complianceDaysWindow),
        dashboardSummaryKey,
        CacheKey.HealthScore,
    )

/** Marks the dose and says how to take it back. Shows no toast; [markIntakeQuickUndoable] does. */
suspend fun MedicationsStore.markIntakeQuickReturningUndo(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): Pair<WriteOutcome, IntakeMarkUndo?> {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled to null
    val preSnapshot = todayIntakes.firstOrNull { it.id == intakeId }
    val synthParsed = MedicationsStore.parseSynthesizedPlaceholderID(intakeId)
    if (synthParsed != null) {
        val result = markSynthesizedPlaceholderReturningReceipt(intakeId, status, now, injectionSite)
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled to null
        val mark = result.mark?.takeIf { result.outcome.didLand } ?: return result.outcome to null
        return result.outcome to IntakeMarkUndo(IntakeMarkUndo.Kind.Synthesized(synthParsed.scheduledAt, intakeId, prior = preSnapshot), mark)
    }
    val receipt = markRealIntake(intakeId, status, now, injectionSite)
    if (!authenticatedEffectIsCurrent(sessionLease)) return canceled to null
    // "Later" has no undo either: it recorded nothing.
    val mark = receipt.mark?.takeIf { receipt.outcome.didLand }
    if (mark == null || preSnapshot == null) return receipt.outcome to null
    return receipt.outcome to IntakeMarkUndo(IntakeMarkUndo.Kind.RealIntake(preSnapshot), mark)
}

suspend fun MedicationsStore.undoIntakeMark(token: IntakeMarkUndo) {
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    bumpMutationGeneration()
    // The next tap is a new one, however soon it comes.
    contract.lastQuickMark = null
    when (val kind = token.kind) {
        is IntakeMarkUndo.Kind.RealIntake -> undoOwnMark(token.mark, kind.snapshot, sessionLease)
        is IntakeMarkUndo.Kind.Synthesized -> undoPlaceholderMark(token.mark, kind, sessionLease)
    }
}

/** A dose that had no row of the server: it goes, and what the page showed there before comes back. */
private suspend fun MedicationsStore.undoPlaceholderMark(mark: UnansweredIntake, kind: IntakeMarkUndo.Kind.Synthesized, sessionLease: AuthenticatedSessionLease) {
    val takenBack = IntakeTakenBack(
        medicationId = mark.medicationId, slotAt = kind.scheduledAt, eventId = mark.rowId, optimisticRowId = kind.intakeId, writeKey = mark.writeKey,
    )
    val landed = try {
        // One that never left the phone changed nothing on the server, so there is nothing to read either.
        (takingBack { repo.undo(mark) } == TakeBack.done).also {
            sessionLease.requireCurrent()
            error = null
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        val err = failure.asHLError()
        error = err
        if (!err.shouldPersistToOutbox) {
            explainIfChangedSinceSeen(err)
            return refreshCardComplianceSnapshot(mark.medicationId, sessionLease)
        }
        // The undo waits, and the dose leaves every surface now, as in deleteIntake.
        false
    }
    finishIntakeTakenBack(takenBack, landed = landed, sessionLease = sessionLease)
    if (kind.prior != null && authenticatedEffectIsCurrent(sessionLease)) showAgain(kind.prior, sessionLease)
    if (authenticatedEffectIsCurrent(sessionLease)) refreshCardComplianceSnapshot(mark.medicationId, sessionLease)
}

// MARK: - MEDS-QUICK-MARK-TAKEN

/** Where the last injections went. Empty when nobody can say. */
suspend fun MedicationsStore.recentInjectionSites(medicationID: String, limit: Int = 12): List<InjectionSite> {
    val sessionLease = captureAuthenticatedSessionLease() ?: return emptyList()
    return tryOrNull {
        // Read past the page: what it shows of its rows is not what is asked for here.
        val page = repo.historyPage(medicationID = medicationID, limit = limit)
        sessionLease.requireCurrent()
        page.events.mapNotNull { InjectionSite.parse(it.injectionSite) }
    }.orEmpty()
}

/** The tick on the card. Shown at once, taken back when the server refuses, by the slot for every dose, see [markRealIntake]. */
suspend fun MedicationsStore.markIntakeQuick(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): WriteOutcome {
    if (captureAuthenticatedSessionLease() == null) return canceled
    if (intakeId.startsWith(MedicationIntake.synthesizedPlaceholderPrefix)) {
        return markSynthesizedPlaceholderWithOutcome(intakeId, status, now, injectionSite)
    }
    return markRealIntake(intakeId, status, now, injectionSite).outcome
}

package dev.healthlog.android.stores

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.IntakeUndoPrecondition
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.cancelQueuedReminderIntake
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.MedicationsStore.IntakeMarkUndo
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

private val canceled = WriteOutcome.Failed(HLError.Canceled)

/** Puts a recorded dose right. The row says so at once and takes it back when the server refuses. */
suspend fun MedicationsStore.updateIntake(medicationId: String, eventId: String, patch: MedicationsRepository.IntakePatch): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    val optimisticSnapshot = optimisticallyApply(patch, toIntake = eventId)
    return try {
        val updated = repo.updateIntake(medicationId, eventId, patch)
        sessionLease.requireCurrent()
        if (todayIntakes.any { it.id == eventId }) {
            bumpMutationGeneration()
            todayIntakes = todayIntakes.map { if (it.id == eventId) updated else it }
            swr?.let {
                it.writeThrough(todayIntakesKey, todayIntakes)
                sessionLease.requireCurrent()
            }
        }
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
        val err = failure.asHLError()
        error = IntakeWriteRefusal.explained(err)
        // The outbox sends the same patch.
        if (err.shouldPersistToOutbox) return WriteOutcome.Queued
        restoreIntakeSnapshot(optimisticSnapshot)
        WriteOutcome.Failed(err)
    }
}

/** Seconds: five years, as far back as the server goes. */
val MedicationsStore.Companion.takenAtMaxAge: Double
    get() = 5.0 * 365 * 24 * 60 * 60

internal fun takenAtOutOfRange(): HLError =
    HLError.Server(422, "medications.intake.taken_at.out_of_range", localized("med.intake.taken_at.out_of_range"))

/** "I took it back then and forgot to say so": at its planned time. */
suspend fun MedicationsStore.markIntakeRetroactively(
    medicationId: String,
    eventId: String,
    status: IntakeStatus,
    scheduledAt: Instant,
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
    return updateIntake(medicationId, eventId, patch)
}

// MARK: - Slot pin / unpin

/** The dose belongs to this slot, whatever its time says. */
suspend fun MedicationsStore.pinIntakeToSlot(medicationId: String, eventId: String, slotInstant: Instant): WriteOutcome = updateIntake(
    medicationId, eventId,
    MedicationsRepository.IntakePatch(
        takenAt = MedicationsRepository.PatchField.Absent, forceSlotInstant = MedicationsRepository.PatchField.Value(slotInstant),
    ),
)

suspend fun MedicationsStore.unpinIntake(medicationId: String, eventId: String): WriteOutcome = updateIntake(
    medicationId, eventId,
    MedicationsRepository.IntakePatch(
        takenAt = MedicationsRepository.PatchField.Absent, forceSlotInstant = MedicationsRepository.PatchField.Null,
    ),
)

/** With [expected] the server removes only the row the person saw. */
suspend fun MedicationsStore.deleteIntake(
    medicationId: String,
    eventId: String,
    expected: IntakeUndoPrecondition? = null,
    slotAt: Instant? = null,
    writeKey: String? = null,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    // The slot is read before the row leaves the list.
    val named = IntakeTakenBack(medicationId = medicationId, slotAt = slotAt, eventId = eventId, writeKey = writeKey)
    val takenBack = named.copy(slotAt = MedicationsStore.slot(of = named, `in` = todayIntakes))
    return try {
        repo.deleteIntake(medicationId, eventId, expected)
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
            return WriteOutcome.Failed(notice)
        }
        val err = failure.asHLError()
        error = err
        if (!err.shouldPersistToOutbox) return WriteOutcome.Failed(err)
        // It waits in the outbox, and the dose leaves every surface now.
        finishIntakeTakenBack(takenBack, landed = false, sessionLease = sessionLease)
        WriteOutcome.Queued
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
        if (!result.outcome.didLand || (result.serverEventID == null && result.queuedOperationID == null)) return result.outcome to null
        return result.outcome to IntakeMarkUndo(
            kind = IntakeMarkUndo.Kind.Synthesized(
                medicationId = synthParsed.medicationId,
                scheduledAt = synthParsed.scheduledAt,
                intakeId = intakeId,
                serverEventID = result.serverEventID,
                queuedOperationID = result.queuedOperationID,
            ),
            medicationId = synthParsed.medicationId,
            idempotencyKey = result.idempotencyKey,
            syncVersion = result.syncVersion,
        )
    }
    val outcome = markIntakeQuick(intakeId, status, now, injectionSite)
    if (!authenticatedEffectIsCurrent(sessionLease)) return canceled to null
    if (!outcome.didLand || preSnapshot == null) return outcome to null
    return outcome to IntakeMarkUndo(kind = IntakeMarkUndo.Kind.RealIntake(preSnapshot), medicationId = preSnapshot.medicationId)
}

suspend fun MedicationsStore.undoIntakeMark(token: IntakeMarkUndo) {
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    bumpMutationGeneration()
    when (val kind = token.kind) {
        is IntakeMarkUndo.Kind.RealIntake -> {
            val snapshot = kind.snapshot
            if (todayIntakes.any { it.id == snapshot.id }) {
                todayIntakes = todayIntakes.map { if (it.id == snapshot.id) snapshot else it }
                onIntakesDidChange?.invoke()
            }
            val outcome = markIntakeQuick(intakeId = snapshot.id, status = snapshot.status)
            if (!authenticatedEffectIsCurrent(sessionLease)) return
            finishReopenedRow(snapshot, outcome, writeKey = token.idempotencyKey, sessionLease = sessionLease)
        }
        is IntakeMarkUndo.Kind.Synthesized -> {
            try {
                // What still waits is taken out of the outbox before it is sent.
                if (kind.serverEventID != null) {
                    repo.deleteIntake(
                        medicationId = kind.medicationId,
                        eventId = kind.serverEventID,
                        expected = undoPrecondition(syncVersion = token.syncVersion, idempotencyKey = token.idempotencyKey),
                    )
                } else if (kind.queuedOperationID != null) {
                    repo.cancelQueuedReminderIntake(operationID = kind.queuedOperationID)
                }
                sessionLease.requireCurrent()
                val takenBack = IntakeTakenBack(
                    medicationId = kind.medicationId, slotAt = kind.scheduledAt, eventId = kind.serverEventID,
                    optimisticRowId = kind.intakeId, writeKey = token.idempotencyKey,
                )
                finishIntakeTakenBack(takenBack, landed = kind.serverEventID != null, sessionLease = sessionLease)
                sessionLease.requireCurrent()
                error = null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                if (!authenticatedEffectIsCurrent(sessionLease)) return
                val err = failure.asHLError()
                error = err
                explainIfChangedSinceSeen(err)
            }
            refreshCardComplianceSnapshot(kind.medicationId, sessionLease)
        }
    }
}

// MARK: - MEDS-QUICK-MARK-TAKEN

/** Where the last injections went. Empty when nobody can say. */
suspend fun MedicationsStore.recentInjectionSites(medicationID: String, limit: Int = 12): List<InjectionSite> {
    val sessionLease = captureAuthenticatedSessionLease() ?: return emptyList()
    return tryOrNull {
        val page = repo.intakeHistory(medicationID = medicationID, limit = limit)
        sessionLease.requireCurrent()
        page.events.mapNotNull { InjectionSite.parse(it.injectionSite) }
    }.orEmpty()
}

/** The tick on the card. Shown at once, taken back when the server refuses. */
suspend fun MedicationsStore.markIntakeQuick(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    if (intakeId.startsWith(MedicationIntake.synthesizedPlaceholderPrefix)) {
        return markSynthesizedPlaceholderWithOutcome(intakeId, status, now, injectionSite)
    }
    if (!beginMark(intakeId)) return WriteOutcome.Success
    try {
        // A reload took the row away meanwhile: nothing to do.
        val original = todayIntakes.firstOrNull { it.id == intakeId } ?: return WriteOutcome.Success
        // The nine o'clock dose ticked at eleven was taken at nine.
        val isLateTick = status == IntakeStatus.taken && original.status == IntakeStatus.pending && original.scheduledAt < now
        val resolvedTakenAt = if (isLateTick) original.scheduledAt else now
        bumpMutationGeneration()
        replaceToday(
            MedicationIntake(
                id = original.id,
                medicationId = original.medicationId,
                scheduledAt = original.scheduledAt,
                takenAt = if (status == IntakeStatus.taken) resolvedTakenAt else original.takenAt,
                status = status,
            ),
        )
        onIntakesDidChange?.invoke()
        val writeKey = IdempotencyKey()
        return try {
            val saved = repo.record(intakeId, status, resolvedTakenAt, injectionSite, writeKey)
            sessionLease.requireCurrent()
            noteOwnMark(original, status, resolvedTakenAt, writeKey.raw, awaitsUpload = false)
            todayIntakes = todayIntakes.map { if (it.id == intakeId) saved else it }
            swr?.let {
                it.writeThrough(todayIntakesKey, todayIntakes)
                sessionLease.requireCurrent()
                it.invalidate(intakeSiblingKeys)
                sessionLease.requireCurrent()
            }
            onIntakesDidChange?.invoke()
            complianceRefreshTask?.cancel()
            complianceRefreshTask = Task { refreshCardComplianceSnapshot(original.medicationId, sessionLease) }
            WriteOutcome.Success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
            val already = failure as? MedicationAlreadyTaken
            val err = already?.notice ?: failure.asHLError()
            error = err
            if (err.shouldPersistToOutbox) {
                noteOwnMark(original, status, resolvedTakenAt, writeKey.raw, awaitsUpload = true)
                return WriteOutcome.Queued
            }
            settleRefusedMark(intakeId, original, already)
            WriteOutcome.Failed(err)
        }
    } finally {
        endMark(intakeId)
    }
}

private fun MedicationsStore.replaceToday(row: MedicationIntake) {
    todayIntakes = todayIntakes.map { if (it.id == row.id) row else it }
}

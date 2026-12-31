package dev.healthlog.android.stores

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationListLayout
import dev.healthlog.android.models.MedicationListLayoutPatch
import dev.healthlog.android.models.carryingCategoryLabel
import dev.healthlog.android.models.endingCourse
import dev.healthlog.android.models.offersCourseStart
import dev.healthlog.android.models.serverEndsCourseNow
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.endCourse
import dev.healthlog.android.repositories.listLayout
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.startCourse
import dev.healthlog.android.repositories.updateListLayout
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.MedicationsStore.SynthesizedMarkReceipt
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException

private val canceled = WriteOutcome.Failed(HLError.Canceled)

/** Everything that counts doses of a plan. */
private val MedicationsStore.planSiblingKeys: List<CacheKey>
    get() = listOf(dashboardSummaryKey, CacheKey.HealthScore, CacheKey.MedicationsCompliance(days = MedicationsStore.complianceDaysWindow))

/** The new medication joins the list with the id the server gave it. */
suspend fun MedicationsStore.create(body: MedicationsRepository.MedicationCreate): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    return write(sessionLease) {
        val created = repo.create(body)
        sessionLease.requireCurrent()
        bumpMutationGeneration()
        medications = listOf(created) + medications
    }
}

/** Until the server answered, the page keeps the old values. */
suspend fun MedicationsStore.update(id: String, patch: MedicationsRepository.MedicationPatch): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    return write(sessionLease) {
        val updated = repo.update(id, patch)
        sessionLease.requireCurrent()
        placeUpdated(updated)
    }
}

private fun MedicationsStore.placeUpdated(updated: Medication) {
    bumpMutationGeneration()
    medications = if (medications.any { it.id == updated.id }) medications.map { if (it.id == updated.id) updated else it } else medications + updated
}

/** The row of the server after a write takes the place of the one here, and the reminders are planned anew. */
internal suspend fun MedicationsStore.adoptUpdated(updated: Medication, sessionLease: AuthenticatedSessionLease) {
    placeUpdated(updated)
    writeListThrough(sessionLease)
}

/** A list that was never read holds no more than what was changed here. Stored it would pass for the whole one, and the reminders of the others would go. */
private suspend fun MedicationsStore.storeList() {
    val swr = swr ?: return
    // Beside an old empty list this is no list, only what was entered here. The next start would take it for the whole one.
    if (hasLoadedMedications && !isEmptyUnconfirmed) swr.writeThrough(CacheKey.MedicationsList, medications) else swr.invalidate(listOf(CacheKey.MedicationsList))
}

private suspend fun MedicationsStore.writeListThrough(sessionLease: AuthenticatedSessionLease) {
    swr?.let {
        storeList()
        sessionLease.requireCurrent()
        it.invalidate(planSiblingKeys)
        sessionLease.requireCurrent()
    }
    reconcileSpeziSchedulerIfAvailable()
}

private suspend fun MedicationsStore.write(sessionLease: AuthenticatedSessionLease, change: suspend () -> Unit): WriteOutcome = try {
    change()
    writeListThrough(sessionLease)
    WriteOutcome.Success
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (failure: Exception) {
    if (!authenticatedEffectIsCurrent(sessionLease)) {
        canceled
    } else {
        val err = failure.asHLError()
        error = err
        if (err.shouldPersistToOutbox) WriteOutcome.Queued else WriteOutcome.Failed(err)
    }
}

/** To the archive at once. A refusal brings it back, and until then it can be undone. */
suspend fun MedicationsStore.archive(id: String, now: Instant = HLClock.now()): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    val original = medications.firstOrNull { it.id == id } ?: return WriteOutcome.Failed(HLError.Unknown("Medication not found"))
    bumpMutationGeneration()
    val archived = archiving(original, at = now)
    medications = medications.map { if (it.id == id) archived else it }
    swr?.let {
        storeList()
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        it.invalidate(planSiblingKeys)
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
    }
    reconcileSpeziSchedulerIfAvailable()
    undoCoordinator?.enqueue(message = localized("undo.medication.archived")) {
        if (!sessionLease.isCurrent()) return@enqueue
        val neverSent = repo.withdrawQueuedArchive(id)
        if (!sessionLease.isCurrent()) return@enqueue
        // The row stands as it was at once. One the server has, or may have, is switched on again, which waits without a connection.
        putBack(original, sessionLease)
        // One that was off before stays off: the archiving changed nothing.
        if (neverSent || !original.active || !sessionLease.isCurrent()) return@enqueue
        // Refused: the server still has it in the archive.
        if (unarchive(id) is WriteOutcome.Failed && sessionLease.isCurrent()) putBack(archived, sessionLease)
    }
    return try {
        repo.archive(id)
        sessionLease.requireCurrent()
        WriteOutcome.Success
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        val err = failure.asHLError()
        error = err
        if (err.shouldPersistToOutbox) return WriteOutcome.Queued
        putBack(original, sessionLease)
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        undoCoordinator?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
        WriteOutcome.Failed(err)
    }
}

/** The row as it stood before an archiving that did not happen, with the reminders it had taken out of the plan. */
private suspend fun MedicationsStore.putBack(original: Medication, sessionLease: AuthenticatedSessionLease) {
    bumpMutationGeneration()
    medications = medications.map { if (it.id == original.id) original else it }
    storeList()
    if (authenticatedEffectIsCurrent(sessionLease)) reconcileSpeziSchedulerIfAvailable()
}

suspend fun MedicationsStore.unarchive(id: String): WriteOutcome = switchOn(id)

/** An archiving that still waits is taken back first: sent afterwards, it would switch the medication off again. */
private suspend fun MedicationsStore.switchOn(id: String): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    repo.withdrawQueuedArchive(id)
    if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
    return update(id, MedicationsRepository.MedicationPatch(active = true))
}

/** Days in a pause count for nothing. */
suspend fun MedicationsStore.pauseMedication(id: String): WriteOutcome = update(id, MedicationsRepository.MedicationPatch(active = false))

suspend fun MedicationsStore.reactivateMedication(id: String): WriteOutcome = switchOn(id)

/** The course ends now where the server can do that, else with the day. */
suspend fun MedicationsStore.endMedication(id: String, on: Instant = HLClock.now()): WriteOutcome {
    if (medications.firstOrNull { it.id == id }?.serverEndsCourseNow != true) {
        return update(id, MedicationsRepository.MedicationPatch(endsOn = ProfileDay.key(on, profileTimeZone)))
    }
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    val result = try {
        repo.endCourse(medicationID = id).also { sessionLease.requireCurrent() }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        if (failure is HLError.Server && failure.status == 409) {
            // Ended elsewhere.
            load(force = true)
            return if (authenticatedEffectIsCurrent(sessionLease)) WriteOutcome.Success else canceled
        }
        // Never queued: sent later it would end at another moment.
        val wrapped = failure.asHLError()
        error = wrapped
        return WriteOutcome.Failed(wrapped)
    }
    bumpMutationGeneration()
    medications = medications.map { if (it.id == id) it.endingCourse(result, now = on) else it }
    reconcileSpeziSchedulerIfAvailable()
    val swr = swr ?: return WriteOutcome.Success
    storeList()
    if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
    swr.invalidate(listOf(todayIntakesKey) + planSiblingKeys)
    return if (authenticatedEffectIsCurrent(sessionLease)) WriteOutcome.Success else canceled
}

/** A new course from today, only where the server offers one. */
suspend fun MedicationsStore.startCourse(id: String, on: Instant = HLClock.now()): WriteOutcome {
    if (medications.firstOrNull { it.id == id }?.offersCourseStart != true) return canceled
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    try {
        repo.startCourse(medicationID = id, startsOn = ProfileDay.key(on, profileTimeZone))
        sessionLease.requireCurrent()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        val wrapped = failure.asHLError()
        error = wrapped
        return WriteOutcome.Failed(wrapped)
    }
    load(force = true)
    return if (authenticatedEffectIsCurrent(sessionLease)) WriteOutcome.Success else canceled
}

/** The saved order. Without one the list stands as the server sent it. */
internal suspend fun MedicationsStore.fetchListLayout(sessionLease: AuthenticatedSessionLease) {
    val layout = tryOrNull { repo.listLayout() } ?: return
    if (authenticatedEffectIsCurrent(sessionLease)) listLayout = layout
}

/** As Swift builds it: what is not named here is gone until the server answers. */
private fun archiving(medication: Medication, at: Instant): Medication = Medication(
    id = medication.id,
    name = medication.name,
    dose = medication.dose,
    treatmentClass = medication.treatmentClass,
    category = medication.category,
    dosesPerUnit = medication.dosesPerUnit,
    schedule = medication.schedule,
    lastTakenAt = medication.lastTakenAt,
    todayEventCount = medication.todayEventCount,
    notificationsEnabled = medication.notificationsEnabled,
    active = false,
    archivedAt = at,
    trackIntake = medication.trackIntake,
    recordedSchedule = medication.recordedSchedule,
).carryingCategoryLabel(medication.categoryLabel)

suspend fun MedicationsStore.mark(intake: String, status: IntakeStatus) {
    markIntakeQuick(intakeId = intake, status = status)
}

// MARK: - A dose without a row of the server

internal suspend fun MedicationsStore.markSynthesizedPlaceholderWithOutcome(
    intakeId: String,
    status: IntakeStatus,
    now: Instant,
    injectionSite: InjectionSite? = null,
): WriteOutcome = markSynthesizedPlaceholderReturningReceipt(intakeId, status, now, injectionSite).outcome

/** With what its undo has to prove. */
internal suspend fun MedicationsStore.markSynthesizedPlaceholderReturningReceipt(
    intakeId: String,
    status: IntakeStatus,
    now: Instant,
    injectionSite: InjectionSite? = null,
): SynthesizedMarkReceipt {
    val sessionLease = captureAuthenticatedSessionLease() ?: return SynthesizedMarkReceipt(canceled)
    // A row a fresh answer has replaced between the drawing and the tap: nothing to do.
    val parsed = MedicationsStore.parseSynthesizedPlaceholderID(intakeId) ?: return SynthesizedMarkReceipt(WriteOutcome.Success)
    // A second tap that says the same is the outcome of the first one. Another choice waits for it.
    (claimMark(intakeId, status) as? MarkClaim.Settled)?.let { return SynthesizedMarkReceipt(it.outcome) }
    var receipt: SynthesizedMarkReceipt? = null
    try {
        receipt = when {
            !authenticatedEffectIsCurrent(sessionLease) -> SynthesizedMarkReceipt(canceled)
            waitsAlready(parsed, status, now) -> SynthesizedMarkReceipt(WriteOutcome.Queued)
            else -> writeSynthesizedPlaceholder(intakeId, parsed, status, now, injectionSite, sessionLease)
        }
        return receipt
    } finally {
        endMark(intakeId, outcome = receipt?.outcome)
    }
}

/** The same answer for this slot lies in the queue. Under a key of its own a second one would be a second dose. One without a slot is a dose each time. */
private fun MedicationsStore.waitsAlready(slot: SynthesizedPlaceholder, status: IntakeStatus, now: Instant): Boolean =
    (status == IntakeStatus.taken || status == IntakeStatus.skipped) && !MedicationsStore.isTapMoment(slot.scheduledAt, now) &&
        knownDoses().any { it.isAwaitingUpload && !it.isReopened && it.wasTaken == (status == IntakeStatus.taken) && it.isSameSlot(slot.medicationId, slot.scheduledAt) }

private suspend fun MedicationsStore.writeSynthesizedPlaceholder(
    intakeId: String,
    parsed: SynthesizedPlaceholder,
    status: IntakeStatus,
    now: Instant,
    injectionSite: InjectionSite?,
    sessionLease: AuthenticatedSessionLease,
): SynthesizedMarkReceipt {
    val resolvedTakenAt = if (status == IntakeStatus.taken) takeInstant(slot = parsed.scheduledAt, now = now) else null
    val pin = pinBeforeTheWindow(parsed.medicationId, parsed.scheduledAt, status, takenAt = resolvedTakenAt ?: now)
    // So far ahead the dose is an extra one. Its slot stays open and must not look taken for a moment.
    val leavesSlotOpen = resolvedTakenAt != null && pin == null && MedicationsStore.isExtraDose(parsed.scheduledAt, resolvedTakenAt)
    val optimistic = MedicationIntake(
        id = intakeId,
        medicationId = parsed.medicationId,
        scheduledAt = parsed.scheduledAt,
        takenAt = resolvedTakenAt,
        status = status,
    )
    val operationID = UUID.randomUUID()
    val idempotencyKey = IdempotencyKey()
    val mark = MedicationsStore.ownMark(parsed.medicationId, status, parsed.scheduledAt, resolvedTakenAt ?: now, idempotencyKey.raw)
        .takeIf { status == IntakeStatus.taken || status == IntakeStatus.skipped }
    try {
        if (!leavesSlotOpen) appendOrReplaceOptimisticSynth(optimistic)
        val written = repo.recordFromReminderReturningReceipt(
            medicationId = parsed.medicationId,
            scheduledFor = parsed.scheduledAt,
            status = status,
            takenAt = resolvedTakenAt ?: now,
            injectionSite = injectionSite,
            forceSlotInstant = pin,
            operationID = operationID,
            idempotencyKey = idempotencyKey,
        )
        sessionLease.requireCurrent()
        invalidateAfterSynthMark(sessionLease)
        sessionLease.requireCurrent()
        // The planned dose is open again when the answer puts this one on another slot, or on none.
        val isPlanned = !MedicationsStore.isTapMoment(parsed.scheduledAt, now)
        if (isPlanned && (leavesSlotOpen || !MedicationsStore.answers(written?.slot, parsed.scheduledAt))) {
            removeOptimisticSynth(intakeId)
            readTodayAfterDelete()
        }
        scheduleComplianceRefresh(parsed.medicationId, sessionLease)
        return SynthesizedMarkReceipt(WriteOutcome.Success, mark?.answered(written?.rowID, written?.syncVersion))
    } catch (already: MedicationAlreadyTaken) {
        // Taken elsewhere. Nothing was written, so there is nothing to undo, and the slot shows that dose. iOS shows it open until the next load.
        if (!authenticatedEffectIsCurrent(sessionLease)) return SynthesizedMarkReceipt(canceled)
        error = already.notice
        if (MedicationsStore.answers(already.slot, parsed.scheduledAt)) {
            settleRefusedMark(intakeId, optimistic, already)
        } else {
            // That dose is on another slot, or on none. This one is as open as before.
            removeOptimisticSynth(intakeId)
            readTodayAfterRefusal()
        }
        invalidateAfterSynthMark(sessionLease)
        return SynthesizedMarkReceipt(WriteOutcome.Failed(already.notice))
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return SynthesizedMarkReceipt(canceled)
        val err = IntakeWriteRefusal.explained(failure.asHLError())
        error = err
        if (err.shouldPersistToOutbox) {
            // The outbox sends it. The row it makes carries this key.
            return SynthesizedMarkReceipt(WriteOutcome.Queued, mark)
        }
        removeOptimisticSynth(intakeId)
        return SynthesizedMarkReceipt(WriteOutcome.Failed(err))
    }
}

private fun MedicationsStore.appendOrReplaceOptimisticSynth(intake: MedicationIntake) {
    bumpMutationGeneration()
    todayIntakes = if (todayIntakes.any { it.id == intake.id }) {
        todayIntakes.map { if (it.id == intake.id) intake else it }
    } else {
        todayIntakes + intake
    }
    onIntakesDidChange?.invoke()
}

/** The open dose shows again. */
internal fun MedicationsStore.removeOptimisticSynth(id: String) {
    bumpMutationGeneration()
    todayIntakes = todayIntakes.filter { it.id != id }
    onIntakesDidChange?.invoke()
}

internal suspend fun MedicationsStore.invalidateAfterSynthMark(sessionLease: AuthenticatedSessionLease) {
    val swr = swr ?: return
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    swr.invalidate(listOf(todayIntakesKey) + intakeSiblingKeys)
}

/** Saves the order of the list. It shows at once and goes back when the server refuses it. */
suspend fun MedicationsStore.setListOrder(order: List<String>): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return canceled
    val capped = order.take(MedicationListLayout.orderMaxEntries)
    val previous = listLayout
    if (capped == previous.order) return WriteOutcome.Success
    listLayout = previous.copy(order = capped)
    return try {
        val resolved = repo.updateListLayout(MedicationListLayoutPatch(order = capped))
        sessionLease.requireCurrent()
        listLayout = resolved
        WriteOutcome.Success
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return canceled
        val err = failure.asHLError()
        error = err
        if (failure is HLError && err.shouldPersistToOutbox) return WriteOutcome.Queued
        listLayout = previous
        WriteOutcome.Failed(err)
    }
}

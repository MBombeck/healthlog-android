package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.repositories.IntakeUndoPrecondition
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.MedicationDoseWords
import java.time.Instant
import kotlin.math.abs

/** Marks a dose and offers to take it back. */
suspend fun MedicationsStore.markIntakeQuickUndoable(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return WriteOutcome.Failed(HLError.Canceled)
    if (status == IntakeStatus.taken && !bulkAnswersAlreadyTaken) {
        val notice = alreadyTakenAfterReread(intakeId, now)
        if (notice != null) {
            if (!authenticatedEffectIsCurrent(sessionLease)) return WriteOutcome.Failed(HLError.Canceled)
            error = notice
            return WriteOutcome.Failed(notice)
        }
    }
    val (outcome, undo) = markIntakeQuickReturningUndo(intakeId, status, now, injectionSite)
    if (!authenticatedEffectIsCurrent(sessionLease)) return WriteOutcome.Failed(HLError.Canceled)
    if (undo != null) {
        val name = medications.firstOrNull { it.id == undo.medicationId }?.name
        undoCoordinator?.enqueue(message = MedicationsStore.markToast(status, name, at = now)) {
            if (sessionLease.isCurrent()) undoIntakeMark(undo)
        }
    }
    return outcome
}

/** "Lisinopril: taken, 08:12". */
internal fun MedicationsStore.Companion.markToast(status: IntakeStatus, name: String?, at: Instant): String {
    val trimmed = name?.trimmingWhitespacesAndNewlines().orEmpty()
    val isTaken = status == IntakeStatus.taken
    return when {
        trimmed.isEmpty() && isTaken -> localized("undo.medication.taken")
        trimmed.isEmpty() -> localized("undo.medication.skipped")
        isTaken -> MedicationDoseWords.toastTaken(name = trimmed, time = HLTimeFormat.time(at, UserDefaults.standard))
        else -> MedicationDoseWords.toastSkipped(name = trimmed)
    }
}

/** Then the server refuses a second dose by itself. */
internal val MedicationsStore.bulkAnswersAlreadyTaken: Boolean
    get() = MedicationCapabilities.isOpen(MedicationCapability.bulkAlreadyTaken, contract.capabilityDefaults)

/** Seconds after which today is read again before a dose is taken. */
internal val MedicationsStore.Companion.takeRereadAfter: Double
    get() = 3.0 * 60

/** Somebody may have taken the dose since the list was read. A second one must not follow. */
internal suspend fun MedicationsStore.alreadyTakenAfterReread(intakeId: String, now: Instant): HLError? {
    if (swr == null) return null
    val target = derivedTodayIntakes.firstOrNull { it.id == intakeId }?.takeIf { it.status != IntakeStatus.taken } ?: return null
    val fresh = lastFreshTodayIntakesAt
    if (fresh != null && now.timeIntervalSince(fresh) < MedicationsStore.takeRereadAfter) return null
    load(force = true)
    val taken = MedicationsStore.takenSibling(of = target, `in` = derivedTodayIntakes) ?: return null
    return MedicationAlreadyTaken(takenAt = taken.takenAt, source = taken.takenVia).notice
}

internal fun MedicationsStore.Companion.takenSibling(of: MedicationIntake, `in`: List<MedicationIntake>): MedicationIntake? =
    `in`.firstOrNull {
        it.medicationId == of.medicationId && it.status == IntakeStatus.taken && abs(it.scheduledAt.timeIntervalSince(of.scheduledAt)) < 60
    }

/** The dose the person saw, by its version or by the key it went out under. */
internal fun MedicationsStore.undoPrecondition(syncVersion: Int? = null, idempotencyKey: String?): IntakeUndoPrecondition? =
    IntakeUndoPrecondition.of(syncVersion, idempotencyKey)

internal suspend fun MedicationsStore.explainIfChangedSinceSeen(error: HLError) {
    if (IntakeUndoPrecondition.isInvalidPrecondition(error)) {
        this.error = IntakeUndoPrecondition.invalidPreconditionNotice
    } else if (IntakeUndoPrecondition.isChangedSinceSeen(error)) {
        reportChangedSinceSeen()
    }
}

/** Somebody changed the dose since. Nothing was removed, and the page reads it again. */
internal suspend fun MedicationsStore.reportChangedSinceSeen(): WriteOutcome {
    val notice = IntakeUndoPrecondition.changedSinceSeenNotice
    error = notice
    swr?.invalidate(listOf(todayIntakesKey) + intakeSiblingKeys)
    return WriteOutcome.Failed(notice)
}

/** Already gone is what the person wanted. */
internal suspend fun MedicationsStore.settleChangedSinceSeenDelete(
    eventId: String,
    takenBack: IntakeTakenBack,
    sessionLease: AuthenticatedSessionLease,
): WriteOutcome {
    if (intakeIsGoneFromToday(eventId, takenBack, sessionLease)) return WriteOutcome.Success
    if (!authenticatedEffectIsCurrent(sessionLease)) return WriteOutcome.Failed(HLError.Canceled)
    return reportChangedSinceSeen()
}

/** Only a row that was in today's list can be judged. */
private suspend fun MedicationsStore.intakeIsGoneFromToday(
    eventId: String,
    takenBack: IntakeTakenBack,
    sessionLease: AuthenticatedSessionLease,
): Boolean {
    if (todayIntakes.none { it.id == eventId }) return false
    val fresh = tryOrNull { repo.todayIntakes() } ?: return false
    if (!authenticatedEffectIsCurrent(sessionLease) || fresh.any { it.id == eventId }) return false
    bumpMutationGeneration()
    forgetTake(takenBack, slotAt = takenBack.slotAt)
    todayIntakes = fresh
    onIntakesDidChange?.invoke()
    swr?.let {
        it.writeThrough(todayIntakesKey, todayIntakes)
        if (authenticatedEffectIsCurrent(sessionLease)) it.invalidate(intakeSiblingKeys)
    }
    return true
}

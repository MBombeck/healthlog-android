package dev.healthlog.android.stores

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.IntakeUndoPrecondition
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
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
import kotlinx.coroutines.withTimeoutOrNull

// inlined: ownWriteKey, serverEventID, queuedOperationID: the mark of IntakeMarkUndo
// omitted: marked: "Later" has no undo here, so an undo is always one of a take or a skip

/** Marks a dose and offers to take it back. */
suspend fun MedicationsStore.markIntakeQuickUndoable(
    intakeId: String,
    status: IntakeStatus,
    now: Instant = HLClock.now(),
    injectionSite: InjectionSite? = null,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return WriteOutcome.Failed(HLError.Canceled)
    repeatedTap(intakeId, status, now)?.let { return it }
    var markedId = intakeId
    if (!bulkAnswersAlreadyTaken) {
        val tapped = derivedTodayIntakes.firstOrNull { it.id == intakeId }
        checkedBeforeMark += intakeId
        val notice = try {
            alreadyTakenAfterReread(intakeId, now)
        } finally {
            checkedBeforeMark -= intakeId
        }
        if (notice != null) {
            if (!authenticatedEffectIsCurrent(sessionLease)) return WriteOutcome.Failed(HLError.Canceled)
            contract.lastQuickMark = null
            error = notice
            return WriteOutcome.Failed(notice)
        }
        if (tapped != null) markedId = rowAfterReread(tapped, status)
    }
    val (outcome, undo) = markIntakeQuickReturningUndo(markedId, status, now, injectionSite)
    if (!authenticatedEffectIsCurrent(sessionLease)) return WriteOutcome.Failed(HLError.Canceled)
    // Refused, the next tap is a new try.
    if (!outcome.didLand) contract.lastQuickMark = null
    if (undo != null) {
        val name = medications.firstOrNull { it.id == undo.medicationId }?.name
        undoCoordinator?.enqueue(message = MedicationsStore.markToast(status, name, at = now)) {
            if (sessionLease.isCurrent()) undoIntakeMark(undo)
        }
    }
    return outcome
}

/**
 * Two taps are one dose. On a card the first tap settles the dose that is due,
 * and the next one a moment later finds the evening's; for a medication taken as
 * needed every tap is a dose of its own. So the second half of a double tap does
 * nothing, and a second dose without a slot within a minute of the first is
 * told to be recorded already, the rule of the server for its single route.
 * Another button is no double tap, however soon it comes: that would be a tap
 * nobody answers. Null when the tap counts. iOS has no such rule.
 */
private fun MedicationsStore.repeatedTap(intakeId: String, status: IntakeStatus, now: Instant): WriteOutcome? {
    if (status != IntakeStatus.taken && status != IntakeStatus.skipped) return null
    val placeholder = MedicationsStore.parseSynthesizedPlaceholderID(intakeId)
    val medicationId = placeholder?.medicationId ?: todayIntakes.firstOrNull { it.id == intakeId }?.medicationId ?: return null
    val last = contract.lastQuickMark
    if (last != null && last.medicationId == medicationId) {
        val since = abs(now.timeIntervalSince(last.at))
        if (since < MedicationsStore.doubleTap && last.status == status) return WriteOutcome.Success
        val isWithoutSlot = placeholder != null && MedicationsStore.isTapMoment(placeholder.scheduledAt, now)
        if (since < MedicationsStore.repeatedDose && isWithoutSlot && last.status == IntakeStatus.taken && status == IntakeStatus.taken) {
            // No source: it was this phone.
            val notice = MedicationAlreadyTaken(takenAt = last.at, source = null).notice
            error = notice
            return WriteOutcome.Failed(notice)
        }
    }
    contract.lastQuickMark = QuickMark(medicationId, intakeId, status, at = now)
    return null
}

/** Seconds in which a second tap is the first one again. */
internal val MedicationsStore.Companion.doubleTap: Double
    get() = 1.0

/** Seconds, `REPEAT_TAP_MS` of the server. */
internal val MedicationsStore.Companion.repeatedDose: Double
    get() = 60.0

/** A dose without a planned time is booked for the moment of the tap. The card reads the slots of the day in between. */
internal fun MedicationsStore.Companion.isTapMoment(scheduledAt: Instant, now: Instant): Boolean = abs(now.timeIntervalSince(scheduledAt)) < 5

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

/** Somebody may have taken the dose since the list was read. A second one must not follow, and a skip must not take its place. */
internal suspend fun MedicationsStore.alreadyTakenAfterReread(intakeId: String, now: Instant): HLError? {
    if (swr == null) return null
    val target = derivedTodayIntakes.firstOrNull { it.id == intakeId }?.takeIf { it.status != IntakeStatus.taken } ?: return null
    val fresh = lastFreshTodayIntakesAt
    if (fresh != null && now.timeIntervalSince(fresh) < MedicationsStore.takeRereadAfter) return null
    // The read goes on, but a server that does not answer must not hold the dose.
    val reading = Task { load(force = true) }
    withTimeoutOrNull((MedicationsStore.doseConfirmationHoldCap * 1000).toLong()) { reading.join() }
    val taken = MedicationsStore.takenSibling(of = target, `in` = derivedTodayIntakes) ?: return null
    return MedicationAlreadyTaken(takenAt = taken.takenAt, source = taken.takenVia).notice
}

/**
 * The list that was read again may have the dose under another row, or not at
 * all. The person tapped a slot, so a take goes to that slot. Without a row
 * there is nothing left to skip, and [markRealIntake] says so.
 */
private fun MedicationsStore.rowAfterReread(tapped: MedicationIntake, status: IntakeStatus): String {
    if (derivedTodayIntakes.any { it.id == tapped.id }) return tapped.id
    val moved = derivedTodayIntakes.firstOrNull { it.isDose(of = tapped.medicationId, at = tapped.slot) }
    return moved?.id ?: if (status == IntakeStatus.taken) MedicationIntake.synthesizedPlaceholderID(tapped.medicationId, tapped.slot) else tapped.id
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
    readTodayAfterRefusal()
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
    val generation = mutationGeneration
    if (todayIntakes.none { it.id == eventId }) return false
    val fresh = tryOrNull { repo.todayIntakes() } ?: return false
    if (!authenticatedEffectIsCurrent(sessionLease) || fresh.any { it.id == eventId }) return false
    val isLatest = generation == mutationGeneration
    bumpMutationGeneration()
    forgetTake(takenBack, slotAt = takenBack.slotAt)
    if (isLatest) {
        keepDayBefore()
        // Own writes that still wait stay on the page.
        todayIntakes = MedicationsStore.foldingResolvedDoses(
            knownDoses(), into = fresh, asOf = MedicationsStore.ledgerCutoff(HLClock.now()), listAsOf = null, reopenings = resolvedDoseLedger.reopenings(),
        )
        contract.todayListDay = accountDayKey
    } else {
        // Another dose was marked during the read. This answer does not know it, so it speaks for the one row only.
        todayIntakes = todayIntakes.filter { it.id != eventId }
    }
    onIntakesDidChange?.invoke()
    swr?.let {
        writeTodayThrough(it)
        if (authenticatedEffectIsCurrent(sessionLease)) it.invalidate(intakeSiblingKeys)
    }
    return true
}

package dev.healthlog.android.stores

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.repositories.IntakeAnsweredSlot
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.logIntakeReturningSlot
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** A dose at any time, planned or not. */
suspend fun MedicationsStore.logIntakeFree(
    medicationId: String,
    takenAt: Instant,
    skipped: Boolean,
    scheduledFor: Instant? = null,
    doseTaken: String? = null,
    injectionSite: InjectionSite? = null,
    forceSlotInstant: Instant? = null,
    extraDose: Boolean = false,
): WriteOutcome {
    val sessionLease = captureAuthenticatedSessionLease() ?: return WriteOutcome.Failed(HLError.Canceled)
    val plans = medications.firstOrNull { it.id == medicationId }?.schedule?.entries.orEmpty()
    // The one plan, counted from the last dose: every dose is the open one, and after a skipped one the server knows no slot to pin.
    val isOnlyRolling = plans.singleOrNull()?.cadence is Cadence.Rolling
    val pin = scheduledFor?.takeIf { forceSlotInstant == null && !extraDose && !isOnlyRolling }
        ?.let { pinBeforeTheWindow(medicationId, it, if (skipped) IntakeStatus.skipped else IntakeStatus.taken, takenAt) }
    // The past slots of a rolling plan are its takes, so the server refuses a pin on the open one. By its name it takes the dose.
    val named = forceSlotInstant?.takeIf { slot -> isOnlyRolling || plans.any { it.cadence is Cadence.Rolling } && slot <= takenAt }
    return try {
        repo.logIntakeReturningSlot(
            medicationId, named ?: scheduledFor.takeIf { pin == null }, takenAt, skipped, doseTaken, injectionSite, (forceSlotInstant ?: pin).takeIf { named == null }, extraDose,
            byNameAlone = isOnlyRolling,
            likelySlot = if (scheduledFor == null && forceSlotInstant == null && !extraDose && !skipped) likelySlot(medicationId, takenAt) else null,
        )
        sessionLease.requireCurrent()
        // It may belong to another day, so the lists are read again and not patched.
        swr?.let {
            it.invalidate(listOf(todayIntakesKey) + intakeSiblingKeys)
            sessionLease.requireCurrent()
        }
        refreshCardComplianceSnapshot(medicationId, sessionLease)
        sessionLease.requireCurrent()
        WriteOutcome.Success
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return WriteOutcome.Failed(HLError.Canceled)
        val already = failure as? MedicationAlreadyTaken
        val err = already?.notice ?: failure.asHLError()
        error = IntakeWriteRefusal.explained(err)
        // The lists still show the slot as open.
        if (already != null) readTodayAfterRefusal()
        if (!err.shouldPersistToOutbox) return WriteOutcome.Failed(err)
        // No answer brings a new list, and the card would go on offering the dose that waits.
        foldResolvedDoseLedger()
        onIntakesDidChange?.invoke()
        WriteOutcome.Queued
    }
}

/** The open dose of today the server would count this one for: due from an hour before its time until four hours after it, the nearest one. */
private fun MedicationsStore.likelySlot(medicationId: String, takenAt: Instant): Instant? = listedIntakes
    .filter { it.medicationId == medicationId && !it.isSettled && !it.isSynthesizedPlaceholder }.map { it.slot }
    .filter { takenAt.timeIntervalSince(it) in -DoseTakeRule.dueLead..4 * DoseTakeRule.dueLead }
    .minByOrNull { abs(takenAt.timeIntervalSince(it)) }

/** The open slots of a day and of the hours beside it. Null when the server could not be asked: that says nothing about the day. */
suspend fun MedicationsStore.daySlots(medicationId: String, day: Instant): List<IntakeSlotAttribution.DaySlot>? {
    val calendar = Calendar(profileTimeZone)
    val (from, to) = IntakeSlotAttribution.window(day, calendar)
    val read = tryOrNull { repo.doseHistory(medicationID = medicationId, from = from, to = to, withEarlierSlots = true) } ?: return null
    val medication = medications.firstOrNull { it.id == medicationId } ?: return IntakeSlotAttribution.openDaySlots(read)
    val ledger = withWaitingDoses(read, medication)
    val (start, now) = calendar.startOfDay(day) to HLClock.now()
    val slots = IntakeSlotAttribution.openDaySlots(ledger) { row ->
        if (row.at >= start) return@openDaySlots null
        val known = (dayBefore?.rows.orEmpty() + todayIntakes).firstOrNull { it.isDose(of = medicationId, at = row.at) }
        IntakeSlotAttribution.eveningYieldsAfter(row, medication, profileTimeZone, now, missedAfter = known?.doseState?.missedAfter)
    }
    if (ledger.openDoses != null) return IntakeSlotAttribution.besideRolling(slots, medication)
    // An older server names a dose of days ago with the medication only.
    val forDays = dosesOpenForDays(now).filter { it.medicationId == medicationId }.map {
        val local = it.scheduledAt.atZone(profileTimeZone)
        IntakeSlotAttribution.DaySlot(it.scheduledAt, TimeOfDay(local.hour, local.minute), yieldsAfter = it.doseState?.missedAfter, dose = it.slotDose, staysOpenForDays = true)
    }
    return IntakeSlotAttribution.besideRolling(slots.filter { slot -> forDays.none { it.instant == slot.instant } } + forDays, medication)
}

/** The same for the form, which has to tell "none" from "not known". Nobody waits for it longer than two seconds. */
suspend fun MedicationsStore.formDaySlots(`for`: Medication, day: Instant): IntakeSlotAttribution.DaySlots {
    if (!IntakeSlotAttribution.hasPlan(`for`)) return IntakeSlotAttribution.DaySlots.Known(emptyList())
    val slots = withTimeoutOrNull(2.seconds) { daySlots(medicationId = `for`.id, day = day) } ?: return IntakeSlotAttribution.DaySlots.Unknown
    return IntakeSlotAttribution.DaySlots.Known(slots)
}

fun MedicationsStore.Companion.resolvedSlot(answered: IntakeAnsweredSlot, namedSlot: Boolean, rowScheduledAt: Instant): Instant? =
    answered.resolved(sent = if (namedSlot) rowScheduledAt else null)

// omitted: adHocDaySlots: a tap is stored at once, by what the phone knows. Without a dose it opens the form, which asks the server
// omitted: noteResolvedSlot, noteAnsweredSlot, refreshResolvedSlotsAfterWrite, refreshResolvedBeyondToday: silence reminders of other days, which LocalReminderFeed does
// omitted: refreshResolvedSlotsBeyondToday: silences the reminders of other days, in LocalReminderFeed; port/request-differences.tsv names its request
// inlined: dayRead: formDaySlots

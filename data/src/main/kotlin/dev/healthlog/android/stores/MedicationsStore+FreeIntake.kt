package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.repositories.IntakeAnsweredSlot
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.logIntakeReturningSlot
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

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
    return try {
        repo.logIntakeReturningSlot(
            medicationId, scheduledFor, takenAt, skipped, doseTaken, injectionSite, forceSlotInstant, extraDose,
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
        val err = (failure as? MedicationAlreadyTaken)?.notice ?: failure.asHLError()
        error = IntakeWriteRefusal.explained(err)
        if (err.shouldPersistToOutbox) WriteOutcome.Queued else WriteOutcome.Failed(err)
    }
}

/** The open slots of a day. Null when the server could not be asked; then the dose is an extra one. */
suspend fun MedicationsStore.daySlots(medicationId: String, day: Instant): List<IntakeSlotAttribution.DaySlot>? {
    val calendar = Calendar(profileTimeZone)
    val start = calendar.startOfDay(day)
    val end = calendar.dateByAddingDays(1, to = start)
    val ledger = tryOrNull { repo.doseHistory(medicationID = medicationId, from = start, to = end.addingTimeInterval(-1.0)) } ?: return null
    return IntakeSlotAttribution.openDaySlots(ledger.rows)
}

fun MedicationsStore.Companion.resolvedSlot(answered: IntakeAnsweredSlot, namedSlot: Boolean, rowScheduledAt: Instant): Instant? =
    answered.resolved(sent = if (namedSlot) rowScheduledAt else null)

// omitted: noteResolvedSlot, noteAnsweredSlot, refreshResolvedSlotsAfterWrite, refreshResolvedBeyondToday: silence reminders of other days, with the reminder package

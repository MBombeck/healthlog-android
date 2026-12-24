package dev.healthlog.android.services

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * Which reminders a dose silences that the server already counts as settled.
 * Nothing here records or computes a dose: the server's list is the only input.
 */
object MedicationReminderCompletion {
    /** A slot the server reports as settled. Kept over a restart. */
    @Serializable
    data class ResolvedSlot(val medicationId: String, val scheduledAt: WireDate) {
        /** The same dose, no further apart than [driftTolerance]. */
        fun isSlot(other: ResolvedSlot): Boolean =
            medicationId == other.medicationId && abs(scheduledAt.timeIntervalSince(other.scheduledAt)) <= driftTolerance
    }

    /** An open reminder, as far as it matters here. */
    data class ReminderEvent(val index: Int, val medicationId: String, val start: Instant)

    /** Seconds. Small on purpose: two doses of one medication can lie half an hour apart. */
    const val driftTolerance = 5.0 * 60

    /** Taken or skipped rows of today's list, by the slot the server names, else by the time of the row. */
    fun resolvedSlots(intakes: List<MedicationIntake>): List<ResolvedSlot> = intakes
        .filter { it.status == IntakeStatus.taken || it.status == IntakeStatus.skipped }
        .map { ResolvedSlot(medicationId = it.medicationId, scheduledAt = it.doseState?.slotInstant ?: it.scheduledAt) }

    /**
     * Per slot at most one reminder of the same medication. Reminders ring in
     * the zone of the phone and slots lie in the one of the account, so after a
     * flight the same dose is "08:00" in both and hours apart. The same time on
     * the clock wins over the same moment.
     */
    fun eventsToComplete(
        events: List<ReminderEvent>,
        slots: List<ResolvedSlot>,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
    ): List<Int> {
        val taken = mutableSetOf<Int>()
        for (slot in slots) {
            val candidates = events.filter { it.medicationId == slot.medicationId && it.index !in taken }
            val byWallClock = candidates.firstOrNull { sameWallClock(it.start, deviceTimeZone, slot.scheduledAt, accountTimeZone) }
            val byInstant = candidates
                .filter { abs(it.start.timeIntervalSince(slot.scheduledAt)) <= driftTolerance }
                .minByOrNull { abs(it.start.timeIntervalSince(slot.scheduledAt)) }
            (byWallClock ?: byInstant)?.let { taken += it.index }
        }
        return taken.sorted()
    }

    /** Whether the dose at [start] is one of the settled [slots], by the same rule. */
    fun occurrenceIsResolved(
        medicationId: String,
        start: Instant,
        slots: List<ResolvedSlot>,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
    ): Boolean = slots.any { slot ->
        slot.medicationId == medicationId && (
            sameWallClock(start, deviceTimeZone, slot.scheduledAt, accountTimeZone) ||
                abs(start.timeIntervalSince(slot.scheduledAt)) <= driftTolerance
            )
    }

    private fun sameWallClock(lhs: Instant, lhsZone: ZoneId, rhs: Instant, rhsZone: ZoneId): Boolean =
        lhs.atZone(lhsZone).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES) == rhs.atZone(rhsZone).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
}

// omitted: completeReminders: silences the requests of Spezi; here the plan is made again without the settled doses, see DoseAlarmPlan
// omitted: bannerSlots: the notification of this app names its one dose, see DoseActions
// omitted: wasTaken: tells the watch how a dose was settled

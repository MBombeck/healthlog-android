package dev.healthlog.android.services

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.namesNoSlot
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationReminderClock
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * Which reminders a dose silences that the server already counts as settled.
 * Nothing here records or computes a dose: the server's list is the only input.
 */
object MedicationReminderCompletion {
    /** A slot the server reports as settled. Kept over a restart. */
    @Serializable
    data class ResolvedSlot(
        val medicationId: String,
        val scheduledAt: WireDate,
        /** A take no slot was named for: one at 19:57 leaves the reminder of 20:00. Null in the file of an older build. */
        val isExtra: Boolean? = null,
    ) {
        /** Seconds. How far a reminder it stands for may lie from it; an extra dose stands only for its own minute. */
        val reach: Double
            get() = if (isExtra == true) 60.0 else driftTolerance

        /** The same dose, no further apart than [reach]. */
        fun isSlot(other: ResolvedSlot): Boolean =
            medicationId == other.medicationId && abs(scheduledAt.timeIntervalSince(other.scheduledAt)) <= minOf(reach, other.reach)
    }

    /** An open reminder, as far as it matters here. */
    data class ReminderEvent(
        val index: Int,
        val medicationId: String,
        val start: Instant,
        /** The slot the plan gave the reminder; null for one of an older build. */
        val plannedSlot: Instant? = null,
    )

    /** Seconds. Small on purpose: two doses of one medication can lie half an hour apart. */
    const val driftTolerance = 5.0 * 60

    /** Taken or skipped rows of today's list, by the slot the server names, else by the time of the row. */
    fun resolvedSlots(intakes: List<MedicationIntake>): List<ResolvedSlot> = intakes
        .filter { it.status == IntakeStatus.taken || it.status == IntakeStatus.skipped }
        .map { ResolvedSlot(medicationId = it.medicationId, scheduledAt = it.doseState?.slotInstant ?: it.scheduledAt, isExtra = if (it.namesNoSlot) true else null) }

    /**
     * Per slot at most one reminder of the same medication, the one that stands
     * for it, within [driftTolerance]. The slot the plan gave a reminder counts
     * first, so one planned before a flight is still found; one without stands
     * for the slot the account's clock shows when it rings.
     *
     * Away from home the slot's own instant is no reminder of it: with doses at
     * 08:00 and 14:00 and a phone six hours ahead, Berlin's 08:00 is the moment
     * the 14:00 reminder rings, and matching it silenced that one.
     */
    fun eventsToComplete(
        events: List<ReminderEvent>,
        slots: List<ResolvedSlot>,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
    ): List<Int> {
        val clock = MedicationReminderClock(account = accountTimeZone, device = deviceTimeZone)
        val taken = mutableSetOf<Int>()
        for (slot in slots) {
            events.filter { it.medicationId == slot.medicationId && it.index !in taken }
                .map { it.index to abs((it.plannedSlot ?: clock.slot(ringing = it.start)).timeIntervalSince(slot.scheduledAt)) }
                .filter { (_, gap) -> gap <= slot.reach }
                .minByOrNull { (_, gap) -> gap }
                ?.let { (index, _) -> taken += index }
        }
        return taken.sorted()
    }

    /** Whether the dose that rings at [start] is one of the settled [slots], by the same rule. */
    fun occurrenceIsResolved(
        medicationId: String,
        start: Instant,
        slots: List<ResolvedSlot>,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
        plannedSlot: Instant? = null,
    ): Boolean {
        val named = plannedSlot ?: MedicationReminderClock(account = accountTimeZone, device = deviceTimeZone).slot(ringing = start)
        return slots.any { it.isSlot(ResolvedSlot(medicationId, named)) }
    }
}

// omitted: completeReminders: silences the requests of Spezi; here the plan is made again without the settled doses, see DoseAlarmPlan
// omitted: bannerSlots: the notification of this app names its one dose, see DoseActions
// omitted: wasTaken: tells the watch how a dose was settled

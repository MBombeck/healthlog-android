package dev.healthlog.android.models

import dev.healthlog.android.models.MedicationRecurrenceEngine.Context
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.ResolvedReminderPlan
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** A dose somebody took care of: taken or skipped, here or elsewhere, sent or still waiting to be sent. */
data class MedicationSettledDose(
    val medicationId: String,
    /** The slot it counts for; the moment of the take for one without a slot. */
    val slotAt: Instant,
    val takenAt: Instant? = null,
    val wasTaken: Boolean = true,
    /** A take no slot was named for. It settles a slot only when it stands on it to the minute. */
    val isExtra: Boolean = false,
) {
    companion object {
        /** A taken or skipped row of today's list; null for an open one. */
        fun of(row: MedicationIntake): MedicationSettledDose? {
            if (row.status != IntakeStatus.taken && row.status != IntakeStatus.skipped) return null
            return MedicationSettledDose(
                medicationId = row.medicationId, slotAt = row.doseState?.slotInstant ?: row.scheduledAt,
                takenAt = row.takenAt, wasTaken = row.status == IntakeStatus.taken, isExtra = row.namesNoSlot,
            )
        }
    }
}

/** The shape of a take without a slot: filed under the moment it was taken, and no slot named. */
val MedicationIntake.namesNoSlot: Boolean
    get() = status == IntakeStatus.taken && doseState?.slotInstant == null && takenAt == scheduledAt

/**
 * **The one rule for a medication's next dose.**
 *
 * 1. The server names it (`nextDueAt`, else the current dose), unless that very
 *    slot is settled: taken or skipped, early too, on another device too, and
 *    also while the write still waits in the outbox.
 * 2. If it is settled, or the server names none, the next dose is the first one
 *    of the plan after now that is not settled.
 * 3. A settled dose stands for one slot, the nearest within five minutes; an
 *    extra dose for none. Taking it back opens the slot, and the server's word
 *    counts again.
 *
 * Every surface reads its medications through [settling], so none of them finds
 * a `nextDueAt` or an overdue flag about a dose that is done.
 */
object MedicationNextDose {
    /** Seconds. How far a settled dose may lie from the slot it stands for. */
    private const val reach = ResolvedReminderPlan.driftTolerance
    private const val sameSlot = 60.0

    /** Doses settled ahead of time that are passed over at most. */
    private const val maxSettledAhead = 64

    /** The dose to name. [medication] may come straight from the list or from [settling]. */
    fun next(
        medication: Medication,
        currentDose: ComplianceCurrentDose? = null,
        settled: List<MedicationSettledDose> = emptyList(),
        timeZone: ZoneId,
        now: Instant,
        serverNamesDose: Boolean = MedicationCapabilities.isOpen(MedicationCapability.currentDoseOpenSlot, UserDefaults.standard),
    ): Instant? {
        val known = settling(medication, settled, timeZone = timeZone, now = now)
        val due = known.nextDueAt
        if (due != null && (due > now || known.hasOpenOverdueDose)) return due
        // Since server #1641 a `nextDueAt` behind without the flag is the dose inside
        // its on-time window. The current dose is the fresher read.
        if (serverNamesDose) {
            val target = currentDose?.targetAt
            if (target != null) {
                if (!isSettled(target, known, settled, timeZone, now)) return target
            } else if (due != null && planned(due, known, settled, timeZone, now).let { it == null || it > now }) {
                return due
            }
        }
        return planned(now, known, settled, timeZone, now)
    }

    /**
     * [medication] as the surfaces read it: a `nextDueAt` about a settled dose
     * gives way to the plan's next open one, and is not overdue. The last take
     * and today's count know the doses the list was read without.
     *
     * [openSlots] are doses today's list holds open. One still ahead that lies
     * before the server's date was taken back after the list was read.
     */
    fun settling(
        medication: Medication,
        doses: List<MedicationSettledDose>,
        openSlots: List<Instant> = emptyList(),
        timeZone: ZoneId,
        now: Instant,
    ): Medication {
        val own = doses.filter { it.medicationId == medication.id }
        val take = own.filter { it.wasTaken }.mapNotNull { it.takenAt }.filter { it <= now }.maxOrNull()
        val calendar = Calendar(timeZone)
        val result = medication.copy(
            lastTakenAt = listOfNotNull(take, medication.lastTakenAt).maxOrNull(),
            todayEventCount = medication.todayEventCount?.let { counted -> maxOf(counted, slotCount(own.filter { calendar.isDate(it.slotAt, inSameDayAs = now) })) },
        )
        val due = medication.nextDueAt ?: return result
        val done = settling(due, medication, own, timeZone, now)
        if (done != null) {
            val next = planned(now, result, own, timeZone, now, anchor = done.takenAt.takeIf { done.wasTaken }, settledSlot = due)
            return result.copy(nextDueAt = next, nextDose = SlotDoseAnswer.unsaid, nextDueOverdue = false)
        }
        val open = openSlots.filter { it > now && it < due.addingTimeInterval(-sameSlot) }.minOrNull()
        return if (due > now && open != null && !isSettled(open, medication, own, timeZone, now)) result.copy(nextDueAt = open, nextDose = SlotDoseAnswer.unsaid) else result
    }

    /** Of a rule the app cannot read only the server knows the day, and it holds until the server names another. An answer without one names none. */
    fun keepingTheNamedDay(medication: Medication, before: List<Medication>): Medication {
        if (medication.nextDueAt != null || medication.schedule.entries.none { it.unreadRule != null }) return medication
        val old = before.firstOrNull { it.id == medication.id && it.schedule == medication.schedule } ?: return medication
        return medication.copy(nextDueAt = old.nextDueAt, nextDose = old.nextDose)
    }

    /** One slot counts once: today's list and the ledger may both hold it. */
    private fun slotCount(doses: List<MedicationSettledDose>): Int = doses.map { it.slotAt }.sorted()
        .fold(emptyList<Instant>()) { slots, slot -> if (slots.isEmpty() || slot.timeIntervalSince(slots.last()) >= sameSlot) slots + slot else slots }.size

    /** Whether the plan has a dose at [slot], to the minute. */
    fun isPlanned(slot: Instant, medication: Medication, timeZone: ZoneId, now: Instant): Boolean {
        val context = Context(medication, timeZone, now).copy(serverNextDueAt = null)
        val minute = slot.addingTimeInterval(1 - sameSlot)..slot.addingTimeInterval(sameSlot - 1)
        return medication.schedule.entries.any { MedicationRecurrenceEngine.occurrences(minute, it, context).isNotEmpty() }
    }

    fun isSettled(slot: Instant, medication: Medication, doses: List<MedicationSettledDose>, timeZone: ZoneId, now: Instant): Boolean =
        settling(slot, medication, doses, timeZone, now) != null

    /**
     * The dose that settles [slot]. One that lies off it counts only when no
     * other dose of the plan is nearer: two doses can be minutes apart.
     */
    private fun settling(slot: Instant, medication: Medication, doses: List<MedicationSettledDose>, timeZone: ZoneId, now: Instant): MedicationSettledDose? {
        val near = doses.filter { it.medicationId == medication.id }.map { it to abs(it.slotAt.timeIntervalSince(slot)) }
        near.filter { (_, gap) -> gap < sameSlot }.minByOrNull { (_, gap) -> gap }?.let { (dose, _) -> return dose }
        val context = Context(medication, timeZone, now).copy(serverNextDueAt = null)
        return near.firstOrNull { (dose, gap) ->
            val around = dose.slotAt.addingTimeInterval(-reach)..dose.slotAt.addingTimeInterval(reach)
            gap <= reach && !dose.isExtra && medication.schedule.entries.none { entry ->
                MedicationRecurrenceEngine.occurrences(around, entry, context)
                    .any { abs(it.at.timeIntervalSince(dose.slotAt)) < gap && abs(it.at.timeIntervalSince(slot)) >= sameSlot }
            }
        }?.first
    }

    /**
     * The plan's first dose after [after] that is not settled. A rule the app
     * reads only in part names none: a wrong time is worse than no time.
     *
     * With [settledSlot] (the server's own, now done) a rolling plan counts on
     * from the take ([anchor]), or from the slot itself after a skip.
     */
    private fun planned(
        after: Instant,
        medication: Medication,
        settled: List<MedicationSettledDose>,
        timeZone: ZoneId,
        now: Instant,
        anchor: Instant? = null,
        settledSlot: Instant? = null,
    ): Instant? {
        val base = Context(medication, timeZone, now).copy(serverNextDueAt = null)
        return medication.schedule.entries.filter { it.unreadRule == null }.mapNotNull { entry ->
            val isRolling = entry.cadence is Cadence.Rolling
            var context = if (isRolling && settledSlot != null) base.copy(lastIntakeAt = anchor ?: settledSlot) else base
            var cursor = after
            repeat(maxSettledAhead) {
                val slot = MedicationRecurrenceEngine.nextOccurrence(after = cursor, entry = entry, context = context)?.at ?: return@mapNotNull null
                if (!isSettled(slot, medication, settled, timeZone, now)) return@mapNotNull slot
                if (isRolling) context = context.copy(lastIntakeAt = slot)
                cursor = slot
            }
            null
        }.minOrNull()
    }
}

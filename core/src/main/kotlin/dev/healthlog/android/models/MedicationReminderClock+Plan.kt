package dev.healthlog.android.models

import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationReminderClock
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * The first dose of [entry] that rings after [after], or null when the schedule
 * has none left. [context] is on the account's clock.
 *
 * The search starts where the account's clock reads what the phone reads at
 * that moment. West of home that lies back: this morning's slot has passed on
 * the account's clock while the phone has yet to ring for it. Once the server's
 * next due date has moved on to a later slot, the plan's own rule names it.
 *
 * A dose the phone flew past ([skippedDoses]) takes its place among them by the
 * moment it rings.
 */
fun MedicationReminderClock.nextDose(
    after: Instant,
    entry: ScheduleEntry,
    context: MedicationRecurrenceEngine.Context,
    now: Instant,
): MedicationReminderClock.Dose? {
    val regular = nextRegularDose(after, entry, context, now)
    val skipped = skippedDoses(after, entry, context, now).firstOrNull() ?: return regular
    return if (regular != null && regular.rings < skipped.rings) regular else skipped
}

private fun MedicationReminderClock.nextRegularDose(
    ring: Instant,
    entry: ScheduleEntry,
    context: MedicationRecurrenceEngine.Context,
    now: Instant,
): MedicationReminderClock.Dose? {
    val after = slot(ringing = ring)
    val serverNext = context.serverNextDueAt
    if (after < now && (serverNext == null || serverNext > now)) {
        val passed = MedicationRecurrenceEngine.nextOccurrence(after = after, entry = entry, context = context.withoutServerNextDue)
        if (passed != null && passed.at <= now) return MedicationReminderClock.Dose(slot = passed.at, rings = rings(passed.at))
    }
    return MedicationRecurrenceEngine.nextOccurrence(after = after, entry = entry, context = context)
        ?.let { MedicationReminderClock.Dose(slot = it.at, rings = rings(it.at)) }
}

/**
 * **The doses a flight east skipped, by the moment they ring instead.**
 *
 * Berlin's 08:00 dose, the phone lands in Bangkok at 10:00 local: 08:00 is over
 * there, and at home it is 04:00. The search above starts after 10:00, so the
 * dose was gone from every plan, a one-time one for good. It rings when it would
 * have at home, 14:00 in Bangkok.
 *
 * Empty without a trip: who lives away from the account's zone is reminded once,
 * on the phone's clock.
 */
fun MedicationReminderClock.skippedDoses(
    after: Instant,
    entry: ScheduleEntry,
    context: MedicationRecurrenceEngine.Context,
    now: Instant,
): List<MedicationReminderClock.Dose> {
    val arrival = travels.lastOrNull()?.at ?: return emptyList()
    val end = slot(ringing = arrival)
    // No two zones are further apart than 26 hours.
    val span = end.addingTimeInterval(-27.0 * 60 * 60)..end
    var slots = MedicationRecurrenceEngine.occurrences(span, entry, context.withoutServerNextDue).map { it.at }
    val due = context.serverNextDueAt
    if (due != null && MedicationRecurrenceEngine.isSingleSlotCadence(entry.cadence, oneShot = context.oneShot)) {
        fun isDue(slot: Instant) = abs(slot.timeIntervalSince(due)) < 60
        // The server names one open slot; an earlier one still ahead on its clock was taken before its time.
        if (due > now) slots = slots.filterNot { it > now && !isDue(it) }
        if (due in span && slots.none(::isDue)) slots = slots + due
    }
    return slots.map { MedicationReminderClock.Dose(slot = it, rings = freeMoment(rings(it), entry, context)) }
        .filter { it.rings > after && it.rings > arrival }
        .sortedBy { it.rings }
}

/** [ring], or the minute after it when another dose of the entry rings then: two reminders at one instant would be planned as one. */
private fun MedicationReminderClock.freeMoment(ring: Instant, entry: ScheduleEntry, context: MedicationRecurrenceEngine.Context): Instant {
    val there = slot(ringing = ring)
    val taken = MedicationRecurrenceEngine.occurrences(
        there.addingTimeInterval(-30.0)..there.addingTimeInterval(30.0), entry, context.withoutServerNextDue,
    )
    return if (taken.isEmpty()) ring else ring.plusSeconds(60)
}

/** The same plan without the server's own next due date. */
internal val MedicationRecurrenceEngine.Context.withoutServerNextDue: MedicationRecurrenceEngine.Context
    get() = copy(serverNextDueAt = null)

/**
 * **When this phone last changed its zone**, kept over a restart: the first plan
 * after a flight is often made by a process that never knew the old zone.
 *
 * The plan itself writes the change down. That moment, not the landing, is when
 * the reminders of the old zone stop and those of the new one begin.
 */
object DeviceZoneHistory {
    /** Seconds. A dose skipped by a trip rings within 26 hours of it or not at all. */
    const val memory = 48.0 * 60 * 60

    @Serializable
    data class Stored(val zone: String, val travels: List<MedicationReminderClock.Travel> = emptyList())

    /** The trips that still matter at [now], oldest first, with a new one when [to] is not the zone of the last call. */
    fun travels(to: ZoneId, now: Instant, known: Stored?): Stored {
        val stored = known ?: Stored(zone = to.id)
        val all = if (stored.zone == to.id) stored.travels else stored.travels + MedicationReminderClock.Travel(at = now, from = stored.zone)
        return Stored(zone = to.id, travels = all.filter { abs(now.timeIntervalSince(it.at)) <= memory })
    }
}

// omitted: current: DoseReminders builds the clock from its own file, which an alarm reads without the app
// omitted: defaultsKey, gate: the history lies in the file of the reminders, see DoseReminderStore, and is written under their lock

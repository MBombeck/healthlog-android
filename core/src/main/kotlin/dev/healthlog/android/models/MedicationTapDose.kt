package dev.healthlog.android.models

import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant
import java.time.ZoneId

/**
 * **Which dose "Taken", "Skipped" and "Later" mean when nobody names a time.**
 *
 * 1. The latest dose that is due and open goes first, however late it is. Of
 *    last evening's only one that can still be taken stands among the rows.
 * 2. One to come goes before it only when it is due itself, an hour ahead at
 *    most ([DoseTakeRule.dueLead]), and nearer: with 08:00 forgotten 12:00 is
 *    meant at 11:30 and not at 10:30.
 * 3. With none due it is the next one, up to six hours ahead. Further ahead the
 *    tap records nothing, and the surface opens the form. So it does when a dose
 *    was taken within the last quarter of an hour ([askAgainWithin]) and the next
 *    is more than an hour ahead: such a tap rather asks whether the first counted.
 * 4. One from before the medication was entered is nothing anyone forgot. It is
 *    meant only where no other is in reach.
 *
 * Every surface names the dose before the tap and records that one.
 */
sealed interface MedicationTapDose {
    /** The tap records this dose. */
    data class Dose(val intake: MedicationIntake) : MedicationTapDose

    /** The only open dose is hours ahead: show the form, record nothing. */
    data class Ask(val intake: MedicationIntake) : MedicationTapDose

    /** No open dose is known. */
    data object None : MedicationTapDose

    /** The dose a tap records. */
    val recorded: MedicationIntake?
        get() = (this as? Dose)?.intake

    /** The dose the surface names: the recorded one, or the one it asks about. */
    val named: MedicationIntake?
        get() = when (this) {
            is Dose -> intake
            is Ask -> intake
            None -> null
        }

    companion object {
        /** Seconds. */
        const val askAgainWithin = 15.0 * 60

        /**
         * [rows]: today's, and those of the day before that can still be taken. [takes]: when this medication
         * was taken, as far as [rows] do not say it.
         */
        fun resolve(
            medicationId: String,
            rows: List<MedicationIntake>,
            now: Instant,
            createdAt: Instant? = null,
            takes: List<Instant> = emptyList(),
        ): MedicationTapDose {
            val open = rows.filter { row ->
                row.medicationId == medicationId && (row.status == IntakeStatus.pending || row.status == IntakeStatus.snoozed) &&
                    (row.doseState?.let { MedicationDosePhase.of(it.state) }?.isOpen ?: true)
            }
            val meant = meant(open, now, standsBehind = { isFromBefore(createdAt, it.slotAt, now) }) { it.slotAt } ?: return None
            val taken = takes + rows.filter { it.medicationId == medicationId && it.status == IntakeStatus.taken }.mapNotNull { it.takenAt }
            return if (asks(meant.slotAt, taken, now)) Ask(meant) else Dose(meant)
        }

        /** Whether a tap on the dose of [slot] opens the form first, also where a list names the dose itself. [takes]: when this medication was taken. */
        fun asks(slot: Instant, takes: List<Instant>, now: Instant): Boolean {
            val ahead = slot.timeIntervalSince(now)
            return ahead > DoseTakeRule.pinReach || (ahead > DoseTakeRule.dueLead && takes.any { now.timeIntervalSince(it) in 0.0..askAgainWithin })
        }

        /** Planned for before the medication was entered at [createdAt], and looked at since. */
        internal fun isFromBefore(createdAt: Instant?, slot: Instant, now: Instant): Boolean =
            createdAt != null && createdAt <= now && slot < createdAt

        /**
         * The rules for anything with a time. One that is to come may lie further ahead than a tap records.
         * What [standsBehind] is meant only when none of the others is in reach. [lead]: from how many seconds ahead a
         * dose goes before one that is due.
         */
        internal fun <T> meant(
            slots: List<T>, now: Instant, standsBehind: (T) -> Boolean = { false }, lead: (T) -> Double = { DoseTakeRule.dueLead }, at: (T) -> Instant,
        ): T? {
            val (behind, planned) = slots.partition(standsBehind)
            val meant = nearest(planned, now, lead, at)
            return if (meant != null && at(meant).timeIntervalSince(now) <= DoseTakeRule.pinReach) meant else nearest(behind, now, lead, at) ?: meant
        }

        private fun <T> nearest(slots: List<T>, now: Instant, lead: (T) -> Double, at: (T) -> Instant): T? {
            val due = slots.filter { at(it) <= now }.maxByOrNull(at)
            val next = slots.filter { at(it) > now }.minByOrNull(at)
            if (due == null || next == null) return due ?: next
            val ahead = at(next).timeIntervalSince(now)
            return if (ahead <= lead(next) && ahead < now.timeIntervalSince(at(due))) next else due
        }

        /**
         * The last moment a take of this dose counts. The server's own word when
         * the row carries it, else its default: four hours, five days for a dose
         * that comes weekly or less often, and never into the time of the next
         * one. How long the person wants to be reminded says nothing about it. A
         * snooze gives the dose its grace again.
         */
        fun takeableUntil(row: MedicationIntake, medication: Medication, timeZone: ZoneId, now: Instant): Instant {
            val at = row.slotAt
            // The plan alone: the server's next dose is a single one and hides the others.
            val context = MedicationRecurrenceEngine.Context(medication, timeZone, now).copy(serverNextDueAt = null)
            fun occurrences(from: Double, to: Double, entry: ScheduleEntry) =
                MedicationRecurrenceEngine.occurrences(at.addingTimeInterval(from)..at.addingTimeInterval(to), entry, context)
            val entries = medication.schedule.entries
            val next = entries.mapNotNull { occurrences(60.0, 5 * 24 * hour, it).firstOrNull()?.at }.minOrNull()
            val planned = entries.mapNotNull { entry ->
                val slot = occurrences(-59.0, 59.0, entry).firstOrNull() ?: return@mapNotNull null
                val isSparse = isSparse(entry.cadence)
                val onTimeEnd = at.addingTimeInterval(onTimeSpan(slot.timeOfDay, entry))
                val limit = next?.let {
                    val beforeNext = it.addingTimeInterval(-hour)
                    if (isSparse) maxOf(it.addingTimeInterval(-24 * hour), minOf(beforeNext, at.addingTimeInterval(4 * hour))) else maxOf(beforeNext, onTimeEnd)
                }
                val usual = if (isSparse) at.addingTimeInterval(5 * 24 * hour) else onTimeEnd.addingTimeInterval(3 * hour)
                row.doseState?.missedAfter ?: usual.notAfter(limit)
            }.maxOrNull()
            val end = planned ?: row.doseState?.missedAfter ?: at.addingTimeInterval(DoseTakeRule.pinReach)
            val snoozedUntil = row.snoozedUntil?.takeIf { row.status == IntakeStatus.snoozed } ?: return end
            return maxOf(end, snoozedUntil.addingTimeInterval(hour))
        }

        private const val hour = 60.0 * 60

        private fun Instant.notAfter(limit: Instant?): Instant = if (limit == null) this else minOf(this, limit)

        /** Whether the server grants a dose of this cadence days instead of hours (`fieldShapeFamily`). On two days in a row it does not. */
        fun isSparse(cadence: Cadence): Boolean = when (cadence) {
            is Cadence.Monthly, is Cadence.EveryNMonths, is Cadence.Yearly -> true
            is Cadence.Weekdays -> !hasNeighbours(cadence.days, 1)
            is Cadence.EveryNWeeks -> !hasNeighbours(cadence.days, cadence.interval)
            is Cadence.Legacy -> !cadence.days.isNullOrEmpty() && !hasNeighbours(cadence.days, cadence.intervalWeeks)
            is Cadence.Rolling -> cadence.intervalDays >= 2
            is Cadence.Daily, is Cadence.Cyclic, is Cadence.OneShot, is Cadence.AsNeeded -> false
        }

        /** Saturday and Sunday are neighbours only when every week counts. */
        private fun hasNeighbours(days: Set<Weekday>, intervalWeeks: Int): Boolean {
            val numbers = days.map { it.rawValue }
            return numbers.any { it + 1 in numbers || (it == 6 && intervalWeeks == 1 && 0 in numbers) }
        }

        /** Seconds from the time of a dose to the end of its window, an hour without one. */
        private fun onTimeSpan(time: TimeOfDay, entry: ScheduleEntry): Double {
            val window = entry.doseWindows?.firstOrNull { TimeOfDay.parse(it.timeOfDay) == time } ?: return hour
            val start = TimeOfDay.parse(window.start) ?: return hour
            val end = TimeOfDay.parse(window.end) ?: return hour
            val past = (end.hour - time.hour) * 60 + end.minute - time.minute
            // A window that ends before it starts runs past midnight.
            return maxOf(0, if (end < start) past + 24 * 60 else past) * 60.0
        }
    }
}

/** The slot the server names, else the time the dose is planned for. */
val MedicationIntake.slotAt: Instant
    get() = doseState?.slotInstant ?: scheduledAt

package dev.healthlog.android.models

import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * Which dose of the plan an intake counts for, said before it is saved.
 *
 * Within an hour of a dose time it counts for that dose. After an open dose of
 * the same day it counts for that one however late, and up to six hours before
 * a dose for that, unless the person switches it off. Anything else is an
 * extra dose. A skip always names a dose, by the same rule as a tap at that
 * moment, see [MedicationTapDose].
 */
sealed interface IntakeSlotAttribution {
    data class Counted(val slot: IntakeSlotAttribution.Slot) : IntakeSlotAttribution

    data class Late(val slot: IntakeSlotAttribution.Slot) : IntakeSlotAttribution

    /** [near] is the slot it was close to when the person switched the late count off, so the switch stays. */
    data class Extra(val near: IntakeSlotAttribution.Slot?) : IntakeSlotAttribution

    data class Skip(val slot: IntakeSlotAttribution.Slot) : IntakeSlotAttribution

    /** A skip without a dose to skip. */
    data object NoSlot : IntakeSlotAttribution

    /**
     * The doses of that day are not known, so nothing is said about them: the
     * server finds the slot itself, as it does for every intake without one.
     * iOS 1.7 takes "not known" for "no dose" and sends an extra dose, and the
     * planned one stays open.
     */
    data object Unresolved : IntakeSlotAttribution

    /** A dose time on the day of the chosen time. */
    data class Slot(
        val time: TimeOfDay,
        val instant: Instant,
        /** Minutes to the chosen time, without a sign. */
        val gapMinutes: Double,
        /** How much it is, as the server says it. */
        val dose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    ) {
        val minutesAfterMidnight: Int
            get() = time.hour * 60 + time.minute
    }

    enum class TakeClass { exact, near, extra }

    /**
     * A slot the server accepts on that day: a row of the dose history without
     * a dose and without a skip. A day off has none.
     */
    data class DaySlot(
        val instant: Instant,
        val time: TimeOfDay,
        /**
         * After this moment the slot stands behind the others: a dose taken later is for it only when no
         * other one is due or at most six hours ahead. For last evening's it is the end of the time it can be taken.
         */
        val yieldsAfter: Instant? = null,
        val dose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
        /** Of days ago and open still, by the word of the server. A dose taken any time since may be for it. */
        val staysOpenForDays: Boolean = false,
        /** It stands on no row of the day, so after [yieldsAfter] it is no dose of the day either. */
        val isNamedAsOpenOnly: Boolean = false,
        /** On fixed days, beside a plan counted from the last dose. It goes before one that is due from two hours ahead, as on the server. */
        val isFixedBesideRolling: Boolean = false,
    )

    /** What is known of the open doses of a day. An empty list is an answer, the other two are none. */
    sealed interface DaySlots {
        data object Loading : DaySlots
        data object Unknown : DaySlots
        data class Known(val slots: List<DaySlot>) : DaySlots
    }

    // MARK: Reading it

    /** The slot a dose counts for, on time or late. */
    val countedSlot: Slot?
        get() = when (this) {
            is Counted -> slot
            is Late -> slot
            is Extra, is Skip, is NoSlot, is Unresolved -> null
        }

    /** The slot the switch "count it for the 08:00 dose" names, if it shows. */
    val nearSlot: Slot?
        get() = when (this) {
            is Late -> slot
            is Extra -> near
            is Counted, is Skip, is NoSlot, is Unresolved -> null
        }

    val scheduledFor: Instant?
        get() = when (this) {
            is Counted -> slot.instant
            is Skip -> slot.instant
            is Late, is Extra, is NoSlot, is Unresolved -> null
        }

    val forceSlotInstant: Instant?
        get() = if (this is Late) slot.instant else null

    companion object {
        /** An hour before and after, the window by default. */
        const val onTimeMinutes = 60.0

        /**
         * Further ahead than this, or back into the evening before, it is a dose of its own. The server's
         * `NEAR_SLOT_CEILING_MINUTES`, and the one place the app keeps it: the form,
         * a tap without a time ([MedicationTapDose]) and a write ([dev.healthlog.android.repositories.DoseTakeRule]) read it here.
         */
        const val nearSlotCeilingMinutes = 360.0

        /** At 06:30 the daily 08:00 tablet is meant, not the weekly dose due since yesterday. Seconds. */
        private const val fixedLead = 2 * 60.0 * 60

        // MARK: Dose times

        /** Each time once, sorted. */
        fun slotTimes(of: List<ScheduleEntry>): List<TimeOfDay> =
            of.filter { it.cadence != Cadence.AsNeeded }.flatMap { it.effectiveTimes }.distinct().sorted()

        fun slotTimes(of: Medication): List<TimeOfDay> = if (of.asNeeded) emptyList() else slotTimes(of.schedule.entries)

        fun offersSkip(medication: Medication): Boolean = slotTimes(medication).isNotEmpty()

        /** Without one every dose is an extra one, and nobody has to be asked. */
        fun hasPlan(medication: Medication): Boolean = !medication.asNeeded && medication.schedule.entries.any { it.cadence != Cadence.AsNeeded }

        // MARK: The rule

        fun slotInstant(on: Instant, at: TimeOfDay, calendar: Calendar): Instant =
            calendar.dateBySettingTime(hour = at.hour, minute = at.minute, of = on)

        /**
         * How a dose sits against the slot it is for. One of the past is taken late,
         * however late: how far back it may lie is for [inReach] to say.
         */
        fun classify(slot: Slot?, takenAt: Instant): TakeClass {
            if (slot == null) return TakeClass.extra
            if (slot.gapMinutes <= onTimeMinutes) return TakeClass.exact
            return if (slot.instant <= takenAt || slot.gapMinutes <= nearSlotCeilingMinutes) TakeClass.near else TakeClass.extra
        }

        fun resolve(
            takenAt: Instant,
            times: List<TimeOfDay>,
            skipped: Boolean,
            countNear: Boolean,
            calendar: Calendar,
        ): IntakeSlotAttribution {
            val slots = times.map { DaySlot(instant = slotInstant(on = takenAt, at = it, calendar = calendar), time = it) }
            return resolve(takenAt, DaySlots.Known(slots), skipped = skipped, countNear = countNear)
        }

        // MARK: The day's slots, as the server lists them

        /** With the slots from before the medication was entered: a dose filed later for such a day belongs to its slot as well. */
        fun openDaySlots(
            ledger: MedicationDoseHistoryEnvelope,
            yieldsAfter: (MedicationDoseHistoryRow) -> Instant? = { null },
        ): List<DaySlot> {
            // With two plans a server before 1.51 repeats a taken slot as an open one of the other plan.
            val taken = ledger.slotsToEnter.filter { it.intake?.takenAt != null }.map { it.at }.toSet()
            val listed = openDaySlots(ledger.slotsToEnter, yieldsAfter).distinctBy { it.instant }.filter { it.instant !in taken }
            val open = ledger.openDoses.orEmpty().associateBy { it.at }
            val rows = ledger.slotsToEnter.map { it.at }.toSet()
            return (listed.map { if (it.instant in open) it.copy(staysOpenForDays = true) else it } + open.values.filter { it.at !in rows }.map(::openOnly)).sortedBy { it.instant }
        }

        private fun openOnly(dose: MedicationDoseHistoryEnvelope.EarlierSlot) = DaySlot(
            instant = dose.at, time = dose.timeOfDay?.let { parseTime(it) } ?: TimeOfDay(hour = 0, minute = 0), yieldsAfter = dose.missedAfter, dose = dose.slotDose,
            staysOpenForDays = true, isNamedAsOpenOnly = true,
        )

        /** Marks the doses on fixed days where another plan is counted from the last dose. */
        fun besideRolling(slots: List<DaySlot>, medication: Medication): List<DaySlot> {
            val (rolling, fixed) = medication.schedule.entries.filter { it.cadence != Cadence.AsNeeded }.partition { it.cadence is Cadence.Rolling }
            if (rolling.isEmpty() || fixed.isEmpty()) return slots
            val times = slotTimes(rolling)
            return slots.map { if (it.time in times) it else it.copy(isFixedBesideRolling = true) }
        }

        /** Neither taken nor skipped, by `state`, or by `status` on an older server. [yieldsAfter] says it of each slot, see [DaySlot]. */
        fun openDaySlots(
            rows: List<MedicationDoseHistoryRow>,
            yieldsAfter: (MedicationDoseHistoryRow) -> Instant? = { null },
        ): List<DaySlot> = rows.mapNotNull { row ->
            if (row.kind != "slot") return@mapNotNull null
            val state = row.stateRaw?.lowercase()
            if (state != null) {
                if (state == "taken" || state == "skipped") return@mapNotNull null
            } else {
                when (row.status) {
                    MedicationDoseHistoryStatus.takenOnTime, MedicationDoseHistoryStatus.takenLate,
                    MedicationDoseHistoryStatus.skipped, MedicationDoseHistoryStatus.adHoc,
                    -> return@mapNotNull null
                    MedicationDoseHistoryStatus.missed, MedicationDoseHistoryStatus.upcoming, null -> Unit
                }
            }
            DaySlot(instant = row.at, time = row.timeOfDay?.let { parseTime(it) } ?: TimeOfDay(hour = 0, minute = 0), yieldsAfter(row), row.slotDose)
        }.sortedBy { it.instant }

        /**
         * Until when last evening's dose goes before those of today, in the form as on the card: while it can still
         * be taken. The row's own `missedAfter` says it, for any time that is entered. A server that does not name it
         * there gives only the ledger's state, which is the one of [now] and not of the time that was entered. Due or
         * overdue now it could be taken at any time before; missed now it may have been open then, so the time
         * decides, by the [missedAfter] of today's list where the app has it. A dose that comes every few days can be
         * taken for longer than a form looks back: null.
         */
        fun eveningYieldsAfter(
            row: MedicationDoseHistoryRow, medication: Medication, timeZone: ZoneId, now: Instant, missedAfter: Instant? = null,
        ): Instant? {
            row.missedAfter?.let { return it }
            if (medication.schedule.entries.all { MedicationTapDose.isSparse(it.cadence) }) return null
            val open = MedicationIntake(id = "", medicationId = medication.id, scheduledAt = row.at, status = IntakeStatus.pending)
            val end = missedAfter ?: MedicationTapDose.takeableUntil(open, medication, timeZone, now)
            val isOpenNow = row.stateRaw?.lowercase() in setOf("due", "overdue")
            return if (isOpenNow) maxOf(end, now) else end
        }

        /** `H:mm` or `HH:mm`; seconds after it do not matter. */
        internal fun parseTime(text: String): TimeOfDay? {
            val parts = text.splitOmittingEmpty(':')
            if (parts.size < 2) return null
            val hour = parts[0].swiftInt() ?: return null
            val minute = parts[1].take(2).swiftInt() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return TimeOfDay(hour = hour, minute = minute)
        }

        /** From when to when to read the doses of [day]: the day itself, and the hours beside it that [inReach] may name. */
        fun window(day: Instant, calendar: Calendar): Pair<Instant, Instant> {
            val start = calendar.startOfDay(day)
            val reach = nearSlotCeilingMinutes * 60
            return start.addingTimeInterval(-reach) to calendar.dateByAddingDays(1, to = start).addingTimeInterval(reach - 1)
        }

        /** Those a dose at [takenAt] may be for: of its day, and of the evening before or the morning after when near enough, and one open for days while it is. */
        fun inReach(slots: List<DaySlot>, takenAt: Instant, calendar: Calendar): List<DaySlot> = slots.filter {
            val isOver = it.yieldsAfter?.let { end -> end < takenAt } == true
            when {
                isOver && it.isNamedAsOpenOnly -> false
                calendar.isDate(it.instant, inSameDayAs = takenAt) || abs(it.instant.timeIntervalSince(takenAt)) <= nearSlotCeilingMinutes * 60 -> true
                else -> it.staysOpenForDays && !isOver && it.instant <= takenAt
            }
        }

        private fun slot(of: DaySlot, takenAt: Instant) =
            Slot(time = of.time, instant = of.instant, gapMinutes = abs(of.instant.timeIntervalSince(takenAt)) / 60, dose = of.dose)

        /**
         * The slot a dose at [takenAt] is for, taken or skipped, among those [inReach]. The function a tap asks.
         * To a dose taken after the medication was entered at [createdAt], a slot from before that is no
         * forgotten one: it is meant only where the dose would be an extra one otherwise. The same goes for one
         * of last evening whose time is over, see [DaySlot.yieldsAfter].
         */
        fun meantSlot(takenAt: Instant, daySlots: List<DaySlot>, createdAt: Instant? = null): Slot? = MedicationTapDose.meant(
            daySlots, takenAt,
            standsBehind = { MedicationTapDose.isFromBefore(createdAt, it.instant, takenAt) || it.yieldsAfter?.let { end -> end < takenAt } == true },
            lead = { if (it.isFixedBesideRolling) fixedLead else DoseTakeRule.dueLead },
        ) { it.instant }?.let { slot(it, takenAt) }

        /**
         * [createdAt]: when the medication was entered, see [meantSlot]. A skip reaches as far ahead as a take does.
         * Only [cameFor], the dose the person came to skip, may lie further ahead.
         */
        fun resolve(takenAt: Instant, daySlots: DaySlots, skipped: Boolean, countNear: Boolean, createdAt: Instant? = null, cameFor: DaySlot? = null): IntakeSlotAttribution = when {
            skipped && cameFor != null -> Skip(slot(cameFor, takenAt))
            daySlots is DaySlots.Known -> {
                val meant = meantSlot(takenAt, daySlots.slots, createdAt)
                when {
                    skipped -> if (meant == null || classify(meant, takenAt) == TakeClass.extra) NoSlot else Skip(meant)
                    meant == null -> Extra(near = null)
                    else -> when (classify(meant, takenAt)) {
                        TakeClass.exact -> Counted(meant)
                        TakeClass.near -> if (countNear) Late(meant) else Extra(near = meant)
                        TakeClass.extra -> Extra(near = null)
                    }
                }
            }
            else -> if (skipped) NoSlot else Unresolved
        }

        /**
         * The amount of the dose it counts for, else that of a dose without a time. The hint of one that names no amount is
         * no text to fill in. While nobody knows which of the two it is, an amount is named only when both take it.
         */
        fun configuredDose(medication: Medication, attribution: IntakeSlotAttribution, zone: ZoneId = HLClock.zone()): PlannedDose {
            attribution.countedSlot?.let { slot -> return slot.dose.or { medication.plannedDose(slot.instant, zone) } }
            val unplanned = MedicationSlotDose.unplanned(medication)
            if (attribution != Unresolved) return unplanned
            val planned = medication.plannedDose(slot = null, zone)
            return if (planned == unplanned) planned else PlannedDose(localized("med.dose.amount.byPlan"), stored = "")
        }
    }
}

/** What the intake form writes. */
data class IntakeFormWrite(
    val skipped: Boolean,
    val takenAt: Instant,
    val scheduledFor: Instant?,
    val forceSlotInstant: Instant?,
    /** Said outright: without it the server binds a dose without a slot to the nearest open one. */
    val extraDose: Boolean,
    /** Only when it is not the configured dose. */
    val doseTaken: String?,
) {
    companion object {
        operator fun invoke(
            attribution: IntakeSlotAttribution,
            takenAt: Instant,
            skipped: Boolean,
            dose: String,
            configuredDose: String,
        ): IntakeFormWrite {
            val trimmed = dose.trimmingWhitespacesAndNewlines()
            val configured = configuredDose.trimmingWhitespacesAndNewlines()
            val deviates = !skipped && trimmed.isNotEmpty() && trimmed != configured
            return IntakeFormWrite(
                skipped = skipped,
                takenAt = takenAt,
                scheduledFor = attribution.scheduledFor,
                forceSlotInstant = attribution.forceSlotInstant,
                extraDose = attribution is IntakeSlotAttribution.Extra && !skipped,
                doseTaken = if (deviates) trimmed else null,
            )
        }
    }
}
// omitted: slot: the case is called Counted, because Slot is the type beside it
// omitted: nearestSlot: an open dose of the past goes before a nearer one to come, see meantSlot
// inlined: DayRead: DaySlots, which had the three cases before iOS did
// inlined: canSave: canSave of MedicationIntakeForm.kt

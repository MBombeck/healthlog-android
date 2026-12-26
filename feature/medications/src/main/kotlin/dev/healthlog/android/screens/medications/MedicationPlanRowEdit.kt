package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.ScheduleType
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.repositories.MedicationPlanRows
import dev.healthlog.android.util.HLClock
import java.time.Instant

/**
 * One row of a plan with several rhythms, as the person edits it: how often, and
 * at which times. [applied] puts exactly the changed half into the stored row and
 * leaves the rest of it alone: its name, its dose, its units, its grace, and the
 * rule itself while only a time moved.
 */
data class MedicationPlanRowEdit(val kind: CadenceKind, val sub: CadenceSubControls, val times: List<TimeOfDay>) {
    private val rhythm: CadenceValue
        get() = MedicationCadenceLogic.encode(kind, sub)

    private val timeKeys: List<String>
        get() = times.distinct().sorted().map { MedicationFormLogic.formatTime(it) }

    fun changes(opened: MedicationPlanRowEdit): Boolean = !keepsRhythm(opened) || timeKeys != opened.timeKeys

    fun keepsRhythm(opened: MedicationPlanRowEdit): Boolean = rhythm == opened.rhythm

    /** A row the server takes: at least one time, no more than the rhythm allows, none twice. */
    val isComplete: Boolean
        get() = times.isNotEmpty() && times.size <= MedicationCadenceLogic.maxTimes(kind) && times.toSet().size == times.size

    /** The stored row with this edit in it. */
    fun applied(to: MedicationScheduleDTO, opened: MedicationPlanRowEdit): MedicationScheduleDTO {
        val keepsRhythm = keepsRhythm(opened)
        val keepsTimes = timeKeys == opened.timeKeys
        // New counts of a cycle keep the rule inside it (a cycle of weekdays).
        val keepsRule = keepsRhythm || (kind == CadenceKind.cyclic && opened.kind == CadenceKind.cyclic)
        val value = rhythm
        // The window stays: the server pulls it to the times once one lies outside.
        return to.copy(
            daysOfWeek = if (keepsRule) to.daysOfWeek else null,
            timesOfDay = if (keepsTimes) to.timesOfDay else timeKeys,
            rrule = if (keepsRule) to.rrule else value.rrule,
            rollingIntervalDays = if (keepsRule) to.rollingIntervalDays else value.rollingIntervalDays,
            cyclicOnWeeks = if (keepsRhythm) to.cyclicOnWeeks else value.cyclicOnWeeks,
            cyclicOffWeeks = if (keepsRhythm) to.cyclicOffWeeks else value.cyclicOffWeeks,
            scheduleType = if (keepsRhythm) to.scheduleType else scheduleType,
            doseWindows = if (keepsTimes) to.doseWindows else MedicationCadenceLogic.echoDoseWindows(to.doseWindows, surviving = timeKeys),
        )
    }

    /** A row of its own for this edit. Name, dose and units are the medication's. */
    val asNewRow: MedicationScheduleDTO
        get() {
            val value = rhythm
            return MedicationScheduleDTO(
                windowStart = timeKeys.firstOrNull() ?: "12:00",
                windowEnd = timeKeys.lastOrNull() ?: "12:00",
                timesOfDay = timeKeys,
                rrule = value.rrule,
                rollingIntervalDays = value.rollingIntervalDays,
                cyclicOnWeeks = value.cyclicOnWeeks,
                cyclicOffWeeks = value.cyclicOffWeeks,
                scheduleType = scheduleType,
            )
        }

    private val scheduleType: ScheduleType
        get() = if (kind == CadenceKind.cyclic) ScheduleType.cyclic else ScheduleType.scheduled

    /**
     * The times of this row that another row may dose at on the same day. The
     * server counts two rows of one minute as one dose, so one of the two would
     * vanish. Weekday rows are compared day by day (Monday to Friday and the
     * weekend may share 08:00); every other rhythm can meet any day.
     */
    fun clashes(with: List<MedicationScheduleDTO>): Set<TimeOfDay> {
        val mine = MedicationCadenceLogic.weekdays(kind, sub)
        return with.map { ScheduleEntry.fromDTO(it, oneShot = false) }
            .filter { it.cadence != Cadence.AsNeeded && weekdays(it.cadence).any(mine::contains) }
            .flatMap { entry -> entry.effectiveTimes.filter(times::contains) }
            .toSet()
    }

    companion object {
        /** What one row of several can be. Once and as needed belong to the whole medication. */
        val kinds: List<CadenceKind> = CadenceKind.entries.filter { it != CadenceKind.oneShot && it != CadenceKind.asNeeded }

        /** A new row: daily at noon, until the person says otherwise. */
        fun new(now: Instant = HLClock.now()) =
            MedicationPlanRowEdit(kind = CadenceKind.daily, sub = CadenceSubControls.makeDefault(now = now), times = listOf(TimeOfDay(hour = 12, minute = 0)))

        /** `init?(_:now:)`: the row as it opens; null for one that is not planned (as needed). */
        fun of(row: MedicationScheduleDTO, now: Instant = HLClock.now()): MedicationPlanRowEdit? {
            val entry = ScheduleEntry.fromDTO(row, oneShot = false)
            if (entry.cadence == Cadence.AsNeeded) return null
            val read = MedicationCadenceLogic.infer(entry.cadence, now = now)
            if (read.kind !in kinds) return null
            return MedicationPlanRowEdit(kind = read.kind, sub = read.sub, times = entry.effectiveTimes)
        }

        /** The rule of a row this page shows but does not change: a new rhythm would drop the part the app cannot read (the 15th, an end date). */
        fun fixedRhythm(of: MedicationScheduleDTO): String? {
            val entry = ScheduleEntry.fromDTO(of, oneShot = false)
            return if (entry.unreadRule == null) null else MedicationRhythmText.own(entry)
        }

        private fun weekdays(cadence: Cadence): Set<Weekday> {
            val days = when (cadence) {
                is Cadence.Weekdays -> cadence.days
                is Cadence.EveryNWeeks -> cadence.days
                is Cadence.Legacy -> cadence.days.orEmpty()
                else -> emptySet()
            }
            return days.ifEmpty { Weekday.entries.toSet() }
        }
    }
}

/** What to do with one row of the plan. */
sealed interface MedicationPlanChange {
    data class Edit(val index: Int, val edit: MedicationPlanRowEdit) : MedicationPlanChange

    data class Add(val edit: MedicationPlanRowEdit) : MedicationPlanChange

    data class Remove(val index: Int) : MedicationPlanChange
}

/** `MedicationPlanRows.Refusal`: why a change is not written. */
class MedicationPlanRefusal(val reason: Reason) : Exception() {
    enum class Reason {
        /** Another row doses at this time on the same day. */
        clash,

        /** Nothing to write, or a row the server would refuse. */
        incomplete,

        /** The last planned row stays: a plan without one is no plan. */
        lastRow,
    }
}

/** The rows with one change in them; every other row as it was. Throws a [MedicationPlanRefusal]. */
fun MedicationPlanRows.applying(change: MedicationPlanChange, now: Instant = HLClock.now()): MedicationPlanRows {
    fun refuse(reason: MedicationPlanRefusal.Reason): Nothing = throw MedicationPlanRefusal(reason)
    return when (change) {
        is MedicationPlanChange.Edit -> {
            val row = rows.getOrNull(change.index) ?: refuse(MedicationPlanRefusal.Reason.incomplete)
            val opened = MedicationPlanRowEdit.of(row, now = now) ?: refuse(MedicationPlanRefusal.Reason.incomplete)
            val edit = change.edit
            val mayWrite = edit.isComplete && edit.changes(opened) && (edit.keepsRhythm(opened) || MedicationPlanRowEdit.fixedRhythm(row) == null)
            if (!mayWrite) refuse(MedicationPlanRefusal.Reason.incomplete)
            if (edit.clashes(rowsWithout(change.index)).isNotEmpty()) refuse(MedicationPlanRefusal.Reason.clash)
            copy(rows = rows.mapIndexed { index, stored -> if (index == change.index) edit.applied(stored, opened) else stored })
        }
        is MedicationPlanChange.Add -> {
            if (!change.edit.isComplete) refuse(MedicationPlanRefusal.Reason.incomplete)
            if (change.edit.clashes(rows).isNotEmpty()) refuse(MedicationPlanRefusal.Reason.clash)
            copy(rows = rows + change.edit.asNewRow)
        }
        is MedicationPlanChange.Remove -> {
            if (!canRemove(change.index)) refuse(MedicationPlanRefusal.Reason.lastRow)
            copy(rows = rowsWithout(change.index))
        }
    }
}

/** A row may go while another planned one stays. */
fun MedicationPlanRows.canRemove(index: Int): Boolean = index in rows.indices && rowsWithout(index).any { it.scheduleType != ScheduleType.prn }

private fun MedicationPlanRows.rowsWithout(index: Int): List<MedicationScheduleDTO> = rows.filterIndexed { place, _ -> place != index }

// inlined: infer, weekdays: MedicationCadenceLogic.kt in :core
// inlined: Refusal: MedicationPlanRefusal, an exception in Kotlin

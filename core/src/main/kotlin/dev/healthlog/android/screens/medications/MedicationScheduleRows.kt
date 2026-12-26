package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.MedicationDoseWindowDTO
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay

/**
 * The web keeps several rows per medication, the editor here one cadence over
 * all their times. So label and dose of a row travel back with its time, and
 * rows that are no single cadence are shown but not edited.
 */
object MedicationScheduleRows {
    /** [window]: start and end of the row where they say how long a dose stays on time, because no minutes are set. */
    data class SlotEcho(val label: String?, val dose: String?, val window: Pair<String, String>? = null)

    /** Label, dose and window by `HH:mm`. The first row of a time wins. */
    fun slotEchoes(from: List<ScheduleEntry>): Map<String, SlotEcho> {
        val map = mutableMapOf<String, SlotEcho>()
        for (entry in from) {
            val window = window(entry)
            if (entry.label == null && entry.dose == null && window == null) continue
            for (time in entry.effectiveTimes) {
                map.getOrPut(MedicationFormLogic.formatTime(time)) { SlotEcho(label = entry.label, dose = entry.dose, window = window) }
            }
        }
        return map
    }

    /** Null for several times: there it only runs from the first to the last. */
    private fun window(entry: ScheduleEntry): Pair<String, String>? {
        val end = entry.windowEnd?.takeIf { it != entry.windowStart && entry.reminderGraceMinutes == null && entry.effectiveTimes.size == 1 } ?: return null
        return clock(entry.windowStart.minutes) to clock(end.minutes)
    }

    /**
     * The rows once times of the form were moved ([moves]: the stored time to the one it stands at now, for every time
     * that is still there). Everything a write reads by the time then goes along: label, dose, units and windows. A time
     * that was taken out makes room for one moved onto it, and keeps what it had should it be set again.
     */
    fun moved(entries: List<ScheduleEntry>, moves: Map<TimeOfDay, TimeOfDay>): List<ScheduleEntry> {
        val taken = moves.values.toSet()
        return entries.mapNotNull { entry ->
            val times = entry.effectiveTimes.mapNotNull { moves[it] ?: it.takeIf { own -> own !in taken } }
            if (times.isEmpty()) return@mapNotNull null
            val only = entry.effectiveTimes.singleOrNull()
            entry.copy(
                timesOfDay = times,
                windowStart = if (only == null) times.first() else entry.windowStart.shifted(only, times.single()),
                windowEnd = if (only == null) null else entry.windowEnd?.shifted(only, times.single()),
                doseWindows = movedWindows(entry.doseWindows, moves),
            )
        }
    }

    /** One stored row with its new [times]. Its windows go along; that of several times is left to the server, which pulls it to them. */
    fun moved(row: MedicationScheduleDTO, moves: Map<TimeOfDay, TimeOfDay>, times: List<String>): MedicationScheduleDTO {
        val from = (row.timesOfDay.orEmpty().ifEmpty { listOf(row.windowStart) }).singleOrNull()?.let { TimeOfDay.parse(it) }
        val to = from?.let { moves[it] } ?: from
        fun shifted(time: String): String {
            val stored = TimeOfDay.parse(time)
            return if (stored == null || from == null || to == null) time else clock(stored.shifted(from, to).minutes)
        }
        return row.copy(
            windowStart = shifted(row.windowStart),
            windowEnd = row.windowEnd?.let(::shifted),
            timesOfDay = times,
            doseWindows = MedicationCadenceLogic.echoDoseWindows(movedWindows(row.doseWindows, moves), surviving = times),
        )
    }

    /** The windows of the times, each moved by as many minutes as its time. One ends with the day: the server takes none across midnight. */
    fun movedWindows(windows: List<MedicationDoseWindowDTO>?, moves: Map<TimeOfDay, TimeOfDay>): List<MedicationDoseWindowDTO>? {
        val taken = moves.values.toSet()
        return windows?.mapNotNull { window ->
            val from = TimeOfDay.parse(window.timeOfDay) ?: return@mapNotNull window
            val to = moves[from] ?: return@mapNotNull window.takeIf { from !in taken }
            val by = to.minutes - from.minutes
            fun shifted(time: String) = TimeOfDay.parse(time)?.let { clock((it.minutes + by).coerceIn(0, LAST_MINUTE)) } ?: time
            if (by == 0) window else MedicationDoseWindowDTO(timeOfDay = clock(to.minutes), start = shifted(window.start), end = shifted(window.end))
        }?.ifEmpty { null }
    }

    /** The same for what the form holds by `HH:mm`, such as a choice of units not saved yet. */
    fun <Value> movedSlots(slots: Map<String, Value>, moves: Map<TimeOfDay, TimeOfDay>): Map<String, Value> {
        val keys = moves.entries.associate { (from, to) -> clock(from.minutes) to clock(to.minutes) }
        val left = slots.filterKeys { it !in keys && it !in keys.values }
        return left + slots.filterKeys { it in keys }.mapKeys { keys.getValue(it.key) }
    }

    private const val LAST_MINUTE = 24 * 60 - 1
    private val TimeOfDay.minutes: Int get() = hour * 60 + minute

    /** By as much as a time went [from] one place [to] another, past midnight if need be. */
    private fun TimeOfDay.shifted(from: TimeOfDay, to: TimeOfDay): TimeOfDay {
        val moved = Math.floorMod(minutes + to.minutes - from.minutes, LAST_MINUTE + 1)
        return TimeOfDay(hour = moved / 60, minute = moved % 60)
    }

    private fun clock(minutes: Int): String = MedicationFormLogic.formatTime(TimeOfDay(hour = minutes / 60, minute = minutes % 60))

    /**
     * One cadence, and no time in two rows. A rule read only in part is no
     * single cadence either: a new time would write "the 1st and the 15th" back
     * as "the 1st". Nor are rows with different grace: the form has one, and
     * would write it over all of them. And not more times than the rhythm has
     * in one row: of two plans that count from the last dose one would be gone.
     */
    fun isEditableAsOne(entries: List<ScheduleEntry>): Boolean {
        val first = entries.firstOrNull() ?: return true
        if (entries.any { it.cadence != first.cadence || it.unreadRule != null || it.reminderGraceMinutes != first.reminderGraceMinutes }) return false
        val times = entries.flatMap { it.effectiveTimes }.map { MedicationFormLogic.formatTime(it) }
        val most = MedicationCadenceLogic.maxTimes(if (first.cadence is Cadence.Rolling) CadenceKind.rolling else CadenceKind.daily)
        return times.toSet().size == times.size && times.size <= most
    }
}

internal fun MedicationScheduleDTO.echoing(echo: MedicationScheduleRows.SlotEcho?): MedicationScheduleDTO =
    if (echo == null) {
        this
    } else {
        copy(
            windowStart = echo.window?.first ?: windowStart,
            windowEnd = echo.window?.second ?: windowEnd,
            label = echo.label,
            dose = echo.dose,
            resolvedUnitsPerDose = null,
        )
    }
// omitted: readOnlyLines, MedicationLockedScheduleSection, entries: what the editor of an existing medication shows of rows it cannot hold as one rhythm, comes with it

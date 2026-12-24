package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.ScheduleEntry

/**
 * The web keeps several rows per medication, the editor here one cadence over
 * all their times. So label and dose of a row travel back with its time, and
 * rows that are no single cadence are shown but not edited.
 */
object MedicationScheduleRows {
    data class SlotEcho(val label: String?, val dose: String?)

    /** Label and dose by `HH:mm`. The first row of a time wins. */
    fun slotEchoes(from: List<ScheduleEntry>): Map<String, SlotEcho> {
        val map = mutableMapOf<String, SlotEcho>()
        for (entry in from) {
            if (entry.label == null && entry.dose == null) continue
            for (time in entry.effectiveTimes) {
                map.getOrPut(MedicationFormLogic.formatTime(time)) { SlotEcho(label = entry.label, dose = entry.dose) }
            }
        }
        return map
    }

    /**
     * One cadence, and no time in two rows. A rule read only in part is no
     * single cadence either: a new time would write "the 1st and the 15th" back
     * as "the 1st".
     */
    fun isEditableAsOne(entries: List<ScheduleEntry>): Boolean {
        val first = entries.firstOrNull() ?: return true
        if (entries.any { it.cadence != first.cadence || it.unreadRule != null }) return false
        val times = entries.flatMap { it.effectiveTimes }.map { MedicationFormLogic.formatTime(it) }
        return times.toSet().size == times.size
    }
}

internal fun MedicationScheduleDTO.echoing(echo: MedicationScheduleRows.SlotEcho?): MedicationScheduleDTO =
    if (echo == null) this else copy(label = echo.label, dose = echo.dose, resolvedUnitsPerDose = null)
// omitted: readOnlyLines, MedicationLockedScheduleSection, entries: what the editor of an existing medication shows of rows it cannot hold as one rhythm, comes with it

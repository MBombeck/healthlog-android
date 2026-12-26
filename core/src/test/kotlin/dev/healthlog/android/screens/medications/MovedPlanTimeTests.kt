package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.MedicationDoseWindowDTO
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The time of a plan is moved in the form: what the form does not show goes along. */
class MovedPlanTimeTests {
    private val eight = TimeOfDay(8, 0)
    private val evening = TimeOfDay(20, 0)
    private val stored = listOf(
        ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(eight), windowStart = eight, dose = "5 mg", unitsPerDose = 1.0),
        ScheduleEntry(
            cadence = Cadence.Daily, timesOfDay = listOf(evening), windowStart = evening, label = "Evening", dose = "10 mg", unitsPerDose = 2.0,
            doseWindows = listOf(MedicationDoseWindowDTO(timeOfDay = "20:00", start = "19:30", end = "21:00")),
        ),
    )

    /** What a save of the form sends. */
    private fun written(moves: Map<TimeOfDay, TimeOfDay>, times: List<TimeOfDay> = moves.values.toList()): Map<String, MedicationScheduleDTO> {
        val rows = MedicationScheduleRows.moved(stored, moves)
        return MedicationCadenceLogic.scheduleWrite(
            value = MedicationCadenceLogic.encode(CadenceKind.daily, CadenceSubControls.makeDefault()),
            times = times,
            graceMinutes = 45,
            existingDoseWindows = rows.flatMap { it.doseWindows.orEmpty() },
            slotUnitsPerDose = MedicationCadenceLogic.rawSlotUnitsPerDose(rows),
            slotEchoes = MedicationScheduleRows.slotEchoes(rows),
        ).schedules.associateBy { it.windowStart }
    }

    private fun MedicationScheduleDTO?.said() = listOf(this?.label, this?.dose, this?.unitsPerDose)

    @Test
    fun `a moved time keeps label, dose, units and window`() {
        val rows = written(mapOf(eight to eight, evening to TimeOfDay(21, 30)))
        assertEquals(setOf("08:00", "21:30"), rows.keys)
        assertEquals(listOf(null, "5 mg", 1.0), rows["08:00"].said())
        assertEquals(listOf("Evening", "10 mg", 2.0), rows["21:30"].said())
        assertEquals(listOf(MedicationDoseWindowDTO(timeOfDay = "21:30", start = "21:00", end = "22:30")), rows["21:30"]?.doseWindows)
    }

    @Test
    fun `two times that change places take their doses along`() {
        val rows = written(mapOf(eight to evening, evening to eight))
        assertEquals(listOf("Evening", "10 mg", 2.0), rows["08:00"].said())
        assertEquals(listOf(null, "5 mg", 1.0), rows["20:00"].said())
        assertEquals("07:30", rows["08:00"]?.doseWindows?.single()?.start)
        assertNull(rows["20:00"]?.doseWindows)
    }

    @Test
    fun `a time moved onto one that was taken out keeps its own dose`() {
        assertEquals(listOf("Evening", "10 mg", 2.0), written(mapOf(evening to eight)).getValue("08:00").said())
    }

    @Test
    fun `a new time has nothing of a moved one, and one set again has its own`() {
        val rows = written(mapOf(evening to TimeOfDay(21, 0)), times = listOf(eight, evening, TimeOfDay(21, 0)))
        assertEquals(listOf(null, "5 mg", 1.0), rows["08:00"].said())
        assertEquals(listOf(null, null, null), rows["20:00"].said())
        assertEquals(listOf("Evening", "10 mg", 2.0), rows["21:00"].said())
    }

    @Test
    fun `a window stays within its day`() {
        val windows = MedicationScheduleRows.movedWindows(stored[1].doseWindows, mapOf(evening to TimeOfDay(23, 30)))
        assertEquals(listOf(MedicationDoseWindowDTO(timeOfDay = "23:30", start = "23:00", end = "23:59")), windows)
    }

    @Test
    fun `a row without a list of times moves by its start`() {
        val row = stored[0].copy(timesOfDay = emptyList())
        assertEquals(listOf(TimeOfDay(9, 0)), MedicationScheduleRows.moved(listOf(row), mapOf(eight to TimeOfDay(9, 0))).single().effectiveTimes)
    }

    @Test
    fun `a choice not saved yet moves with its time`() {
        val slots = mapOf("08:00" to 1, "12:00" to 3, "20:00" to 2)
        assertEquals(mapOf("20:00" to 1, "08:00" to 2, "12:00" to 3), MedicationScheduleRows.movedSlots(slots, mapOf(eight to evening, evening to eight)))
    }
}

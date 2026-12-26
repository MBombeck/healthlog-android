package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.MedicationDoseWindowDTO
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private fun written(
        moves: Map<TimeOfDay, TimeOfDay>,
        times: List<TimeOfDay> = moves.values.toList(),
        of: List<ScheduleEntry> = stored,
        graceMinutes: Int? = 45,
    ): Map<String, MedicationScheduleDTO> {
        val rows = MedicationScheduleRows.moved(of, moves)
        return MedicationCadenceLogic.scheduleWrite(
            value = MedicationCadenceLogic.encode(CadenceKind.daily, CadenceSubControls.makeDefault()),
            times = times,
            graceMinutes = graceMinutes,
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

    /** No minutes set: the dose at eight is on time until nine. */
    private val span = ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(eight), windowStart = eight, windowEnd = TimeOfDay(9, 0))

    private fun Map<String, MedicationScheduleDTO>.windows() = values.map { listOf(it.windowStart, it.windowEnd, it.timesOfDay?.joinToString()) }

    @Test
    fun `a window that stands for the grace is kept and moves along`() {
        fun windows(to: TimeOfDay, of: ScheduleEntry = span) = written(mapOf(of.effectiveTimes.single() to to), of = listOf(of), graceMinutes = null).windows().single()
        assertEquals(listOf("08:00", "09:00", "08:00"), windows(to = eight))
        assertEquals(listOf("10:30", "11:30", "10:30"), windows(to = TimeOfDay(10, 30)))
        assertEquals("past midnight", listOf("23:30", "00:30", "23:30"), windows(to = TimeOfDay(23, 30)))
        val night = span.copy(timesOfDay = listOf(TimeOfDay(1, 15)), windowStart = TimeOfDay(22, 0), windowEnd = TimeOfDay(2, 0))
        assertEquals("its start need not be the time", listOf("22:30", "02:30", "01:45"), windows(to = TimeOfDay(1, 45), of = night))
        assertEquals("minutes set now take its place", listOf("08:00", "08:00", "08:00"), written(mapOf(eight to eight), of = listOf(span)).windows().single())
    }

    @Test
    fun `two plans with such a window stay two rows`() {
        // In one row the server would pull the window to both times, from morning to evening.
        val late = span.copy(timesOfDay = listOf(evening), windowStart = evening, windowEnd = TimeOfDay(21, 0))
        val rows = written(mapOf(eight to eight, evening to evening), of = listOf(span, late), graceMinutes = null)
        assertEquals(listOf(listOf("08:00", "09:00", "08:00"), listOf("20:00", "21:00", "20:00")), rows.windows())
    }

    @Test
    fun `plans with different grace are edited one by one`() {
        val plans = listOf(span.copy(reminderGraceMinutes = 30), stored[1].copy(reminderGraceMinutes = 30))
        assertTrue(MedicationScheduleRows.isEditableAsOne(plans))
        assertFalse(MedicationScheduleRows.isEditableAsOne(listOf(plans[0], plans[1].copy(reminderGraceMinutes = 90))))
        assertFalse(MedicationScheduleRows.isEditableAsOne(listOf(plans[0], plans[1].copy(reminderGraceMinutes = null))))
    }

    @Test
    fun `more plans than the form can hold as one are edited one by one`() {
        val rolling = stored.map { it.copy(cadence = Cadence.Rolling(3)) }
        assertFalse("the form has one time for them", MedicationScheduleRows.isEditableAsOne(rolling))
        assertTrue(MedicationScheduleRows.isEditableAsOne(rolling.take(1)))
        val hourly = (6..14).map { stored[0].copy(timesOfDay = listOf(TimeOfDay(it, 0)), windowStart = TimeOfDay(it, 0)) }
        assertFalse("nine times, the form has eight", MedicationScheduleRows.isEditableAsOne(hourly))
        assertTrue(MedicationScheduleRows.isEditableAsOne(hourly.drop(1)))
    }

    @Test
    fun `a single row takes its windows along`() {
        val window = MedicationDoseWindowDTO(timeOfDay = "08:00", start = "07:45", end = "08:30")
        val row = MedicationScheduleDTO(windowStart = "08:00", windowEnd = "09:00", dose = "5 mg", unitsPerDose = 2.0, timesOfDay = listOf("08:00"), doseWindows = listOf(window))
        val nine = MedicationDoseWindowDTO(timeOfDay = "09:00", start = "08:45", end = "09:30")
        assertEquals(
            row.copy(windowStart = "09:00", windowEnd = "10:00", timesOfDay = listOf("09:00"), doseWindows = listOf(nine)),
            MedicationScheduleRows.moved(row, mapOf(eight to TimeOfDay(9, 0)), times = listOf("09:00")),
        )
        val gone = MedicationScheduleRows.moved(row, emptyMap(), times = listOf("12:00"))
        assertNull("the server refuses the window of a time that is gone", gone.doseWindows)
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

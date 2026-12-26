package dev.healthlog.android.models

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A card without a word of the server about the day must not call a dose due on a day that has none. */
class WindowOnDaysWithoutDoseTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(berlin).toInstant()

    private fun medication(cadence: Cadence, unreadRule: String? = null, next: String? = null, isOpen: Boolean = false) = Medication(
        id = "a", name = "Name", dose = "10 mg",
        schedule = MedicationSchedule(
            entries = listOf(ScheduleEntry(cadence = cadence, timesOfDay = listOf(TimeOfDay(8, 0)), windowStart = TimeOfDay(8, 0), unreadRule = unreadRule)),
        ),
        startsOn = at("2026-12-01T00:00"),
        nextDueAt = next?.let(::at),
        nextDueOverdue = isOpen,
    )

    private fun status(medication: Medication, now: String) =
        MedicationWindowStatus.reduce(medication, at(now), berlin, lateMinutes = 60, missedMinutes = 240)

    @Test
    fun `in a week off nothing is open, in a week on it is`() {
        val cyclic = medication(Cadence.Cyclic(weeksOn = 1, weeksOff = 1))
        assertEquals(MedicationWindowStatus.inWindow, status(cyclic, "2026-12-03T08:10"))
        assertEquals(MedicationWindowStatus.late, status(cyclic, "2026-12-03T09:30"))
        assertNull(status(cyclic, "2026-12-10T08:10"))
        assertNull(status(cyclic, "2026-12-10T09:30"))
        assertEquals(MedicationWindowStatus.inWindow, status(cyclic, "2026-12-16T08:10"))
    }

    @Test
    fun `a rhythm the app does not know is open only on the day the server names`() {
        val rule = "FREQ=DAILY;INTERVAL=3"
        assertNull("nobody knows", status(medication(Cadence.Daily, rule), "2026-12-10T08:10"))
        assertNull("another day", status(medication(Cadence.Daily, rule, next = "2026-12-08T08:00", isOpen = true), "2026-12-10T08:10"))
        val today = medication(Cadence.Daily, rule, next = "2026-12-10T08:00", isOpen = true)
        assertEquals(MedicationWindowStatus.inWindow, status(today, "2026-12-10T08:10"))
        assertEquals(MedicationWindowStatus.late, status(today, "2026-12-10T09:30"))
    }
}

package dev.healthlog.android.util

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.DoseAlarmPlan
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationRecurrenceEngine
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The nights the clocks change. A time that comes twice is the first of the
 * two, one that never comes is as much later as the clocks jump. The server
 * has the same rule, and here the pages and the alarms share one function.
 */
class RepeatedHourTest {
    private class Night(zone: String, day: String, val time: TimeOfDay, meant: String) {
        val zone: ZoneId = ZoneId.of(zone)
        val day: LocalDate = LocalDate.parse(day)
        val meant: Instant = Instant.parse(meant)
        val evening: Instant = this.day.minusDays(1).atTime(18, 0).atZone(this.zone).toInstant()
        override fun toString() = "$zone $day"
    }

    private val repeated = listOf(
        Night("Europe/Berlin", "2027-10-31", TimeOfDay(2, 30), "2027-10-31T00:30:00Z"),
        Night("Australia/Sydney", "2027-04-04", TimeOfDay(2, 30), "2027-04-03T15:30:00Z"),
        Night("America/Havana", "2027-11-07", TimeOfDay(0, 30), "2027-11-07T04:30:00Z"),
    )
    private val skipped = listOf(
        Night("Europe/Berlin", "2027-03-28", TimeOfDay(2, 30), "2027-03-28T01:30:00Z"),
        Night("Australia/Sydney", "2027-10-03", TimeOfDay(2, 30), "2027-10-02T16:30:00Z"),
        Night("America/Havana", "2028-03-12", TimeOfDay(0, 30), "2028-03-12T05:30:00Z"),
    )

    private fun medication(time: TimeOfDay) = Medication(
        id = "a", name = "Secretin", dose = "10 mg", startsOn = Instant.parse("2027-01-01T00:00:00Z"),
        schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(time), windowStart = time))),
    )

    @Test
    fun `the pages mean the first of two, and move a time that never comes`() {
        for (night in repeated + skipped) {
            val calendar = Calendar(night.zone)
            val shown = calendar.dateBySettingTime(night.time.hour, night.time.minute, of = calendar.dateByAddingDays(1, to = night.evening))
            assertEquals("$night", night.meant, shown)
        }
    }

    @Test
    fun `the plan means the same moment, and the night has one dose`() {
        for (night in repeated + skipped) {
            val medication = medication(night.time)
            val context = MedicationRecurrenceEngine.Context(medication, timeZone = night.zone, now = night.evening)
            val day = night.evening..night.evening.plusSeconds(24 * 3600)
            assertEquals("$night", listOf(night.meant), MedicationRecurrenceEngine.occurrences(day, entry = medication.schedule.entries.single(), context = context).map { it.at })
        }
    }

    @Test
    fun `the phone rings for it once, also when it plans again between the two`() {
        for (night in repeated + skipped) {
            fun rings(now: Instant) =
                DoseAlarmPlan.plan(listOf(medication(night.time)), now, deviceTimeZone = night.zone, accountTimeZone = night.zone).map { it.ringsAt }
            val next = night.day.plusDays(1).atTime(night.time.hour, night.time.minute).atZone(night.zone).toInstant()
            assertEquals("$night", listOf(night.meant, next), rings(night.evening))
            assertEquals("$night, after it rang", next, rings(night.meant.plusSeconds(60)).first())
        }
    }
}

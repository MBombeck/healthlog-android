package dev.healthlog.android.models

import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.services.MedicationReminderSlot
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationReminderClock
import dev.healthlog.android.widgetshared.MedicationReminderClock.Travel
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A reminder books the dose it was planned for, wherever the phone is.**
 *
 * The account is in Berlin. Whatever the plan sets must on the tap name a slot
 * the account's plan has, ring at that slot's time on the phone's clock, and
 * ring once per slot.
 */
class PlannedSlotTravelTests {
    private class Case(
        val name: String,
        val cadence: Cadence,
        val endsOn: Instant? = null,
        val oneShot: Boolean = false,
        /** The server's next due date, as it stands on Monday 2026-11-23. */
        val nextDueAt: Instant? = null,
    )

    private val berlin = ZoneId.of("Europe/Berlin")
    private val bangkok = ZoneId.of("Asia/Bangkok")
    private val newYork = ZoneId.of("America/New_York")
    private val zones = listOf("Europe/Berlin", "America/New_York", "Atlantic/Canary", "Asia/Bangkok", "Pacific/Auckland", "Pacific/Honolulu").map(ZoneId::of)

    private fun at(day: Int, hour: Int, minute: Int = 0, month: Int = 11, zone: ZoneId = berlin): Instant =
        LocalDateTime.of(2026, month, day, hour, minute).atZone(zone).toInstant()

    private fun day(text: String): Instant = Instant.parse("${text}T00:00:00Z")

    private val monday = at(23, 8)
    private val cases = listOf(
        Case("daily, ends soon", Cadence.Daily, endsOn = day("2026-12-05")),
        Case("daily, open", Cadence.Daily),
        Case("weekdays", Cadence.Weekdays(setOf(Weekday.mon, Weekday.thu))),
        Case("every two weeks, server date", Cadence.EveryNWeeks(interval = 2, days = setOf(Weekday.mon)), nextDueAt = monday),
        Case("every two weeks, own rule", Cadence.EveryNWeeks(interval = 2, days = setOf(Weekday.mon))),
        Case(ON_THE_31ST, Cadence.Monthly(day = 31)),
        Case("monthly on the 23rd, server date", Cadence.Monthly(day = 23), nextDueAt = monday),
        Case("rolling, server date", Cadence.Rolling(intervalDays = 10), nextDueAt = monday),
        Case("once", Cadence.OneShot, oneShot = true),
        Case("three weeks on, one off", Cadence.Cyclic(weeksOn = 3, weeksOff = 1), nextDueAt = monday),
    )
    private val withMonday = cases.filter { it.name != ON_THE_31ST }

    private fun medication(test: Case, vararg times: TimeOfDay = arrayOf(TimeOfDay(8, 0))) = Medication(
        id = "m1", name = "Med", dose = "5 mg",
        schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = test.cadence, timesOfDay = times.toList(), windowStart = times.first()))),
        lastTakenAt = if (test.cadence is Cadence.Rolling) at(13, 8) else null,
        startsOn = if (test.oneShot) day("2026-11-23") else day("2026-11-09"),
        endsOn = test.endsOn, oneShot = test.oneShot, createdAt = day("2026-11-01"), nextDueAt = test.nextDueAt,
    )

    private fun plan(medication: Medication, now: Instant, device: ZoneId, travels: List<Travel> = emptyList(), resolved: List<ResolvedSlot> = emptyList()) =
        DoseAlarmPlan.plan(listOf(medication), now, deviceTimeZone = device, accountTimeZone = berlin, travels = travels, resolved = resolved)

    /** Every slot the account's plan has around the days of the test. */
    private fun slots(medication: Medication, now: Instant): List<Instant> = medication.schedule.entries.flatMap {
        MedicationRecurrenceEngine.occurrences(at(1, 0)..at(1, 0).plus(Duration.ofDays(460)), it, MedicationRecurrenceEngine.Context(medication, berlin, now))
    }.map { it.at }

    @Test
    fun `every alarm names a slot of the plan and rings at its time on the clock of the phone, once`() {
        for (test in cases) for (device in zones) for (now in listOf(at(22, 21, zone = device), at(23, 7, zone = device))) {
            val what = "${test.name}, $device, $now"
            val medication = medication(test)
            val slots = slots(medication, now)
            val alarms = plan(medication, now, device)
            assertTrue(what, alarms.isNotEmpty())
            for (alarm in alarms) {
                val booking = alarm.booking(deviceTimeZone = device, accountTimeZone = berlin)
                val named = booking.pin ?: booking.scheduledFor
                assertTrue("$what: it lies ahead", alarm.ringsAt > now)
                assertTrue("$what: $named is no slot of the plan", slots.any { abs(it.timeIntervalSince(named)) <= 60 })
                assertEquals("$what: the time on the clock", named.atZone(berlin).toLocalDateTime(), alarm.ringsAt.atZone(device).toLocalDateTime())
                if (device == berlin) assertEquals(what, null, booking.pin)
            }
            assertEquals("$what: one reminder per dose", alarms.size, alarms.map { it.doseKey }.toSet().size)
        }
    }

    @Test
    fun `planned at home and rung after a flight, the slot stays the planned one`() {
        val booking = MedicationReminderSlot.booking(monday, plannedSlot = monday, deviceTimeZone = newYork, accountTimeZone = berlin)
        assertEquals(MedicationReminderSlot.Booking(scheduledFor = monday, pin = monday), booking)
    }

    @Test
    fun `west of home a slot past on the account's clock still rings, once it is not taken`() {
        // 03:00 in New York, 09:00 in Berlin: the server already names the dose after this one.
        val now = at(23, 9)
        val later = at(7, 8, month = 12)
        val medication = medication(Case("", Cadence.EveryNWeeks(interval = 2, days = setOf(Weekday.mon)), nextDueAt = later))
        fun named(resolved: List<ResolvedSlot> = emptyList()) = plan(medication, now, newYork, resolved = resolved).map { it.ringsAt to it.slot }
        assertEquals(listOf(at(23, 8, zone = newYork) to monday), named())
        assertEquals(listOf(at(7, 8, month = 12, zone = newYork) to later), named(listOf(ResolvedSlot("m1", monday))))
    }

    @Test
    fun `away, the dose of eight does not silence the one of two that rings at its instant`() {
        val afternoon = MedicationReminderCompletion.ReminderEvent(index = 1, medicationId = "m1", start = at(23, 14, zone = bangkok))
        assertEquals("the same moment", monday, afternoon.start)
        assertEquals(emptyList<Int>(), MedicationReminderCompletion.eventsToComplete(listOf(afternoon), listOf(ResolvedSlot("m1", monday)), bangkok, berlin))
        val planned = afternoon.copy(plannedSlot = monday)
        assertEquals("one planned for it before the flight is", listOf(1), MedicationReminderCompletion.eventsToComplete(listOf(planned), listOf(ResolvedSlot("m1", monday)), bangkok, berlin))
    }

    // MARK: - The day of the flight

    /**
     * Where Monday's dose rings after a flight the phone noticed at [arrival]:
     * its time there if that was still to come, else its time at home if that
     * was. Null: it had rung at home before.
     */
    private fun ring(device: ZoneId, arrival: Instant): Instant? {
        val there = at(23, 8, zone = device)
        return if (there > arrival) there else monday.takeIf { it > arrival }
    }

    @Test
    fun `landed before, during or after its time, an open dose has rung or still rings, once`() {
        for (test in withMonday) for (device in listOf("Europe/Helsinki", "Asia/Bangkok", "Pacific/Auckland", "Europe/London").map(ZoneId::of)) for (hour in -14..12) {
            val arrival = at(23, 0).plus(Duration.ofHours(hour.toLong()))
            val ring = ring(device, arrival)
            for (minutes in listOf(0L, 30L, 360L)) {
                val now = arrival.plus(Duration.ofMinutes(minutes))
                val rings = plan(medication(test), now, device, listOf(Travel(at = arrival, from = berlin.id))).filter { it.slot == monday }.map { it.ringsAt }
                val expected = listOfNotNull(ring?.takeIf { it > now })
                val what = "${test.name}, $device, landed $arrival, planned $now: $rings"
                assertEquals(what, expected.size, rings.size)
                if (expected.isNotEmpty()) assertTrue(what, abs(rings.first().timeIntervalSince(expected.first())) <= 60)
            }
        }
    }

    @Test
    fun `who lives far away is reminded once, on the clock there`() {
        for (test in cases) for (hour in listOf(9, 10, 13)) {
            assertFalse(test.name, plan(medication(test), at(23, hour, zone = bangkok), bangkok).any { it.slot == monday })
        }
    }

    @Test
    fun `a flight with a stop loses no dose on its second leg`() {
        val clock = MedicationReminderClock(berlin, bangkok, listOf(Travel(at(23, 6), berlin.id), Travel(at(23, 7, 30), "Asia/Dubai")))
        assertEquals(monday, clock.rings(slot = monday))
        assertEquals(at(23, 20, zone = bangkok), clock.rings(slot = at(23, 20)))
    }

    @Test
    fun `the skipped dose and the regular one ring both, and one taken silences only itself`() {
        val medication = medication(Case("", Cadence.Daily, endsOn = day("2026-12-05")), TimeOfDay(8, 0), TimeOfDay(14, 0))
        val now = at(23, 10, zone = bangkok)
        val travels = listOf(Travel(at = now, from = berlin.id))
        val afternoon = at(23, 14)
        fun soon(resolved: List<ResolvedSlot> = emptyList()) = plan(medication, now, bangkok, travels, resolved).filter { it.ringsAt < now.plus(Duration.ofHours(6)) }
        assertEquals(setOf(monday, afternoon), soon().map { it.slot }.toSet())
        assertEquals("not at one moment", 2, soon().map { it.ringsAt }.toSet().size)
        assertEquals(listOf(afternoon), soon(listOf(ResolvedSlot("m1", monday))).map { it.slot })
        assertEquals(listOf(monday), soon(listOf(ResolvedSlot("m1", afternoon))).map { it.slot })
    }

    @Test
    fun `the trip is written down once, outlives the process and is forgotten after two days`() {
        val home = DeviceZoneHistory.travels(to = berlin, now = at(22, 12), known = null)
        assertEquals("the first plan knows no trip", emptyList<Travel>(), home.travels)
        val landed = at(23, 4)
        val trip = listOf(Travel(at = landed, from = berlin.id))
        val there = DeviceZoneHistory.travels(to = bangkok, now = landed, known = home)
        assertEquals(trip, there.travels)
        assertEquals(trip, DeviceZoneHistory.travels(to = bangkok, now = landed.plus(Duration.ofHours(1)), known = there).travels)
        assertEquals(emptyList<Travel>(), DeviceZoneHistory.travels(to = bangkok, now = landed.plus(Duration.ofHours(49)), known = there).travels)
    }

    private companion object {
        const val ON_THE_31ST = "monthly on the 31st"
    }
}

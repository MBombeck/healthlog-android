package dev.healthlog.android.models

import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the values from Swift do not hold: several medications, asking again, and the rules only Android has. */
class DoseAlarmPlanTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(berlin).toInstant()
    private fun clock(at: Instant): String = at.atZone(berlin).toLocalDateTime().toString()

    private fun medication(id: String, cadence: Cadence = Cadence.Daily, vararg times: TimeOfDay, change: (Medication) -> Medication = { it }) = change(
        Medication(
            id = id, name = "Name of $id", dose = "10 mg",
            schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = cadence, timesOfDay = times.toList(), windowStart = times.first()))),
            startsOn = Instant.parse("2026-01-01T00:00:00Z"),
        ),
    )

    private fun plan(medications: List<Medication>, now: Instant, resolved: List<ResolvedSlot> = emptyList(), snoozes: List<DoseSnooze> = emptyList()) =
        DoseAlarmPlan.plan(medications, now, deviceTimeZone = berlin, accountTimeZone = berlin, resolved = resolved, snoozes = snoozes)

    private val morning = TimeOfDay(8, 0)
    private val evening = TimeOfDay(20, 0)

    @Test
    fun `in order of time, a critical one as such`() {
        val alarms = plan(
            listOf(medication("b", times = arrayOf(morning, evening)), medication("a", times = arrayOf(morning)) { it.copy(criticalAlarmEnabled = true) }),
            now = at("2026-12-23T07:00"),
        )
        assertEquals(
            listOf("a 2026-12-23T08:00", "b 2026-12-23T08:00", "b 2026-12-23T20:00", "a 2026-12-24T08:00", "b 2026-12-24T08:00", "b 2026-12-24T20:00"),
            alarms.map { "${it.medicationId} ${clock(it.ringsAt)}" },
        )
        assertEquals(setOf("a"), alarms.filter { it.isCritical }.map { it.medicationId }.toSet())
    }

    /** How long a dose stays on time, in minutes, for each alarm of the next two days. */
    private fun grace(vararg times: TimeOfDay, from: TimeOfDay, until: TimeOfDay?, set: Int? = null): List<Long> {
        val row = ScheduleEntry(cadence = Cadence.Daily, timesOfDay = times.toList(), windowStart = from, windowEnd = until, reminderGraceMinutes = set)
        val medication = medication("a", times = arrayOf(from)) { it.copy(schedule = MedicationSchedule(entries = listOf(row))) }
        return plan(listOf(medication), now = at("2026-12-23T00:00")).map { Duration.between(it.occurrence, it.closesAt).toMinutes() }
    }

    /** What the server makes of 08:00 and 20:00 with the first change: the window from the one to the other. */
    @Test
    fun `the window of several times is no grace`() {
        assertEquals(listOf(60L, 60L, 60L, 60L), grace(morning, evening, from = morning, until = evening))
        assertEquals("minutes set come first", listOf(90L, 90L, 90L, 90L), grace(morning, evening, from = morning, until = evening, set = 90))
        assertEquals("the same time twice is one", setOf(30L), grace(morning, morning, from = morning, until = TimeOfDay(8, 30)).toSet())
    }

    @Test
    fun `the window of a single time is its grace`() {
        assertEquals(setOf(105L), grace(morning, from = morning, until = TimeOfDay(9, 45)).toSet())
        assertEquals("a row without a list of times", setOf(105L), grace(from = morning, until = TimeOfDay(9, 45)).toSet())
        assertEquals("past midnight", setOf(150L), grace(TimeOfDay(23, 0), from = TimeOfDay(23, 0), until = TimeOfDay(1, 30)).toSet())
        for (none in listOf(morning, null)) assertEquals(setOf(60L), grace(morning, from = morning, until = none).toSet())
        assertEquals("minutes set come first", setOf(15L), grace(morning, from = morning, until = TimeOfDay(9, 45), set = 15).toSet())
    }

    /** West of the account the server's moment comes first, at two in the night. The dose is one of eight o'clock, wherever the phone is. */
    @Test
    fun `a dose the server names rings once, also west of the account`() {
        val rolling = medication("a", Cadence.Rolling(intervalDays = 2), morning) {
            it.copy(lastTakenAt = at("2026-12-22T08:00"), nextDueAt = at("2026-12-24T08:00"))
        }
        val alarms = DoseAlarmPlan.plan(listOf(rolling), now = at("2026-12-23T08:00"), deviceTimeZone = ZoneId.of("America/New_York"), accountTimeZone = berlin)
        assertEquals("eight in New York", listOf("2026-12-24T14:00"), alarms.map { clock(it.occurrence) })
    }

    @Test
    fun `the night the clocks go forward has a dose at half past two, once`() {
        val alarms = plan(listOf(medication("a", times = arrayOf(TimeOfDay(2, 30)))), now = at("2026-03-28T20:00"))
        assertEquals(listOf("2026-03-29T03:30", "2026-03-30T02:30"), alarms.map { clock(it.occurrence) })
    }

    @Test
    fun `the night the clocks go back has it once, not twice`() {
        val alarms = plan(listOf(medication("a", times = arrayOf(TimeOfDay(2, 30)))), now = at("2026-10-24T20:00"))
        assertEquals(listOf("2026-10-25T02:30", "2026-10-26T02:30"), alarms.map { clock(it.occurrence) })
    }

    /** "Every third day" reads as daily here. Only the server knows the days, so only its next dose rings. */
    @Test
    fun `a rhythm the app does not know rings for the server's next dose alone`() {
        fun unread(cadence: Cadence, next: String?) = medication("a", cadence, morning) { of ->
            of.copy(
                nextDueAt = next?.let(::at),
                schedule = MedicationSchedule(entries = of.schedule.entries.map { it.copy(unreadRule = "FREQ=DAILY;INTERVAL=3") }),
            )
        }
        val now = at("2026-12-23T07:00")
        for (cadence in listOf(Cadence.Daily, Cadence.Weekdays(setOf(Weekday.wed)))) {
            val alarm = plan(listOf(unread(cadence, "2026-12-24T08:00")), now).single()
            assertEquals("2026-12-24T08:00", clock(alarm.occurrence))
            assertEquals("it is the server's own time", at("2026-12-24T08:00"), alarm.slot)
            assertTrue(alarm.closesAt > alarm.occurrence)
            assertEquals("also far ahead", listOf("2026-12-30T08:00"), plan(listOf(unread(cadence, "2026-12-30T08:00")), now).map { clock(it.occurrence) })
            assertEquals("nobody knows when", emptyList<DoseAlarm>(), plan(listOf(unread(cadence, null)), now))
            assertEquals("it lies behind", emptyList<DoseAlarm>(), plan(listOf(unread(cadence, "2026-12-22T08:00")), now))
            val taken = plan(listOf(unread(cadence, "2026-12-24T08:00")), now, resolved = listOf(ResolvedSlot("a", at("2026-12-24T08:00"))))
            assertEquals("taken early", emptyList<DoseAlarm>(), taken)
        }
    }

    /** Every third day at eight and at twenty. The server names the morning, and that says the day of both. */
    @Test
    fun `on the day the server names every time of the entry rings, and on no other`() {
        fun unread(next: String) = medication("a", Cadence.Daily, morning, evening) { of ->
            of.copy(nextDueAt = at(next), schedule = MedicationSchedule(entries = of.schedule.entries.map { it.copy(unreadRule = "FREQ=DAILY;INTERVAL=3") }))
        }
        fun rings(next: String, now: String, zone: ZoneId = berlin, vararg taken: String) =
            DoseAlarmPlan.plan(listOf(unread(next)), at(now), deviceTimeZone = zone, accountTimeZone = berlin, resolved = taken.map { ResolvedSlot("a", at(it)) })
                .map { it.occurrence.atZone(zone).toLocalDateTime().toString() }
        val both = listOf("2026-12-24T08:00", "2026-12-24T20:00")
        assertEquals(both, rings("2026-12-24T08:00", now = "2026-12-23T07:00"))
        assertEquals("on a phone in another zone too", both, rings("2026-12-24T08:00", now = "2026-12-23T07:00", ZoneId.of("America/New_York")))
        assertEquals("nobody has reached the server since the morning", listOf("2026-12-24T20:00"), rings("2026-12-24T08:00", now = "2026-12-24T09:00"))
        assertEquals("the morning was taken early", listOf("2026-12-24T20:00"), rings("2026-12-24T08:00", now = "2026-12-24T07:00", berlin, "2026-12-24T08:00"))
        assertEquals("the server names the evening: the morning is settled", listOf("2026-12-24T20:00"), rings("2026-12-24T20:00", now = "2026-12-24T07:00"))
        assertEquals("a day without a dose", emptyList<String>(), rings("2026-12-24T08:00", now = "2026-12-25T07:00"))
        assertEquals("until it names another day", listOf("2026-12-27T08:00", "2026-12-27T20:00"), rings("2026-12-27T08:00", now = "2026-12-25T07:00"))
    }

    /** Every third day at eight and, as a plan of its own, at twenty. The medication names the morning alone. */
    @Test
    fun `the evening of a second plan rings by the server's list, and no list takes an alarm away`() {
        fun row(time: TimeOfDay, grace: Int) =
            ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(time), windowStart = time, reminderGraceMinutes = grace, unreadRule = "FREQ=DAILY;INTERVAL=3")
        val both = medication("a", times = arrayOf(morning)) {
            it.copy(nextDueAt = at("2026-12-24T08:00"), schedule = MedicationSchedule(entries = listOf(row(morning, 30), row(evening, 90))))
        }
        fun rings(vararg slots: String, of: Medication = both, plan: MedicationSchedule = both.schedule, now: String = "2026-12-24T07:00", taken: List<ResolvedSlot> = emptyList()) =
            DoseAlarmPlan.plan(listOf(of), at(now), berlin, berlin, resolved = taken, named = listOf(NamedDoses("a", plan, slots.map(::at))))
        fun times(alarms: List<DoseAlarm>) = alarms.map { clock(it.occurrence) }
        val list = arrayOf("2026-12-24T08:00", "2026-12-24T20:00", "2026-12-27T08:00", "2026-12-27T20:00")

        assertEquals(list.toList(), times(rings(*list)))
        assertEquals("booked as the server named it", list.map(::at), rings(*list).map { it.slot })
        assertEquals("each with the time of its own plan", listOf(30L, 90L), rings(*list).take(2).map { Duration.between(it.occurrence, it.closesAt).toMinutes() })
        assertEquals("nobody has reached the server since the morning", list.drop(1), times(rings(*list, now = "2026-12-24T09:00")))
        assertEquals("taken early", list.filter { it != "2026-12-24T20:00" }, times(rings(*list, taken = listOf(ResolvedSlot("a", at("2026-12-24T20:00"))))))
        assertEquals("an empty list", listOf("2026-12-24T08:00"), times(rings()))
        assertEquals("one that ends before the next dose", listOf("2026-12-24T08:00"), times(rings("2026-12-21T08:00", "2026-12-21T20:00")))
        assertEquals("one of another plan", listOf("2026-12-24T08:00"), times(rings(*list, plan = MedicationSchedule(entries = listOf(row(morning, 30))))))
        assertEquals("not beyond the last day", list.take(2), times(rings(*list, of = both.copy(endsOn = Instant.parse("2026-12-26T00:00:00Z")))))
    }

    /** The plan the app can read rings by the clock of the phone, and the server's list must not ring for it once more. */
    @Test
    fun `beside a plan the app can read the list adds only what that one lacks`() {
        val row = ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(morning), windowStart = morning, unreadRule = "FREQ=DAILY;INTERVAL=3")
        val daily = ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(evening), windowStart = evening)
        val mixed = medication("a", times = arrayOf(morning)) { it.copy(schedule = MedicationSchedule(entries = listOf(row, daily))) }
        val alarms = DoseAlarmPlan.plan(
            listOf(mixed), at("2026-12-24T07:00"), deviceTimeZone = ZoneId.of("America/New_York"), accountTimeZone = berlin,
            named = listOf(NamedDoses("a", mixed.schedule, listOf(at("2026-12-24T08:00"), at("2026-12-24T20:00")))),
        )
        assertEquals(listOf("2026-12-24T08:00", "2026-12-24T20:00", "2026-12-25T20:00"), alarms.map { clock(it.slot!!) })
    }

    @Test
    fun `an answer without a dose leaves what the server named before`() {
        val plan = medication("a", times = arrayOf(morning)).schedule
        val before = listOf(NamedDoses("a", plan, listOf(at("2026-12-24T08:00"))), NamedDoses("b", plan, listOf(at("2026-12-25T08:00"))))
        assertEquals(before, NamedDoses.merged(before, emptyList()))
        assertEquals(before, NamedDoses.merged(before, listOf(NamedDoses("a", plan, emptyList()))))
        val newer = NamedDoses("a", plan, listOf(at("2026-12-27T08:00")))
        assertEquals(setOf(newer, before[1]), NamedDoses.merged(before, listOf(newer)).toSet())
    }

    /** Twice a day in the weeks on: the server's next one is the morning, and the evening is still to come. */
    @Test
    fun `the server's morning does not swallow the evening of the same day`() {
        val twice = medication("a", Cadence.Cyclic(weeksOn = 1, weeksOff = 3), morning, evening) {
            it.copy(startsOn = Instant.parse("2026-12-18T00:00:00Z"), nextDueAt = at("2026-12-24T08:00"))
        }
        // The first week ends with the 24th.
        val now = at("2026-12-23T21:00")
        assertEquals(listOf("2026-12-24T08:00", "2026-12-24T20:00"), plan(listOf(twice), now).map { clock(it.occurrence) })
        val early = plan(listOf(twice), at("2026-12-24T07:31"), resolved = listOf(ResolvedSlot("a", at("2026-12-24T08:00"))))
        assertEquals("the morning was taken early", listOf("2026-12-24T20:00"), early.map { clock(it.occurrence) })
        val newYork = DoseAlarmPlan.plan(
            listOf(twice), now, deviceTimeZone = ZoneId.of("America/New_York"), accountTimeZone = berlin,
            resolved = listOf(ResolvedSlot("a", at("2026-12-23T20:00"))),
        )
        assertEquals("one ring for each of the two", 2, newYork.map { it.booking(ZoneId.of("America/New_York"), berlin).scheduledFor }.distinct().size)
        assertEquals(2, newYork.size)
    }

    @Test
    fun `two entries that mean the same minute ring once`() {
        val entry = ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(morning), windowStart = morning)
        val twice = medication("a", times = arrayOf(morning)) { it.copy(schedule = MedicationSchedule(entries = listOf(entry, entry))) }
        assertEquals(1, plan(listOf(twice), now = at("2026-12-23T07:00")).count { clock(it.occurrence) == "2026-12-23T08:00" })
    }

    @Test
    fun `asked again it rings again, unless it was taken meanwhile`() {
        val now = at("2026-12-23T08:05")
        val medications = listOf(medication("a", times = arrayOf(morning)))
        val rang = DoseAlarm("a", occurrence = at("2026-12-23T08:00"), ringsAt = at("2026-12-23T08:00"), closesAt = at("2026-12-23T09:00"))
        val snoozes = listOf(DoseSnooze(rang, until = at("2026-12-23T08:35")))
        val again = plan(medications, now, snoozes = snoozes).first()
        assertTrue(again.isSnoozed)
        assertEquals("2026-12-23T08:35", clock(again.ringsAt))
        assertEquals("it still is the dose of eight", "2026-12-23T08:00", clock(again.occurrence))
        val taken = plan(medications, now, resolved = listOf(ResolvedSlot("a", at("2026-12-23T08:00"))), snoozes = snoozes)
        assertEquals("2026-12-24T08:00", clock(taken.first().ringsAt))
        assertEquals("not for a medication that is gone", emptyList<DoseAlarm>(), plan(emptyList(), now, snoozes = snoozes))
    }

    @Test
    fun `a weekly dose already stands five days ahead`() {
        val alarms = plan(listOf(medication("a", Cadence.Weekdays(setOf(Weekday.mon)), morning)), now = at("2026-12-23T07:00"))
        assertEquals(listOf("2026-12-28T08:00"), alarms.map { clock(it.occurrence) })
    }

    @Test
    fun `never more alarms than Android allows, and the next ones stay`() {
        val many = (1..60).map { medication("m$it", times = arrayOf(morning, TimeOfDay(12, 0), evening)) }
        val alarms = plan(many, now = at("2026-12-23T07:00"))
        assertEquals(DoseAlarmPlan.limit, alarms.size)
        assertEquals(60, alarms.count { clock(it.ringsAt) == "2026-12-23T08:00" })
    }

    @Test
    fun `a dose taken here moves a plan that counts from it, without the server`() {
        val rolling = medication("a", Cadence.Rolling(intervalDays = 2), morning) { it.copy(lastTakenAt = at("2026-12-20T08:00")) }
        val now = at("2026-12-22T08:10")
        assertEquals("the old one lies behind", emptyList<DoseAlarm>(), plan(listOf(rolling), now))
        val taken = ResolvedDose("a", slotAt = at("2026-12-22T08:00"), takenAt = at("2026-12-22T08:05"), outcome = MedicationIntakeOutcome.taken)
        val moved = DoseAlarmPlan.applyingOwnTakes(listOf(rolling), listOf(taken), berlin, now)
        assertEquals("2026-12-24T08:00", clock(plan(moved, now).single().occurrence))
        val skipped = taken.copy(outcome = MedicationIntakeOutcome.skipped)
        assertEquals("a skip moves nothing", listOf(rolling), DoseAlarmPlan.applyingOwnTakes(listOf(rolling), listOf(skipped), berlin, now))
    }

    /** Every second day from the last dose, and one more kind of entry: the last dose may be one of the other. */
    @Test
    fun `beside another plan a dose counted from the last one rings only when the server names it`() {
        val rows = listOf(
            ScheduleEntry(cadence = Cadence.Rolling(2), timesOfDay = listOf(evening), windowStart = evening),
            ScheduleEntry(cadence = Cadence.Weekdays(setOf(Weekday.mon)), timesOfDay = listOf(morning), windowStart = morning),
        )
        val mixed = medication("a", times = arrayOf(morning)) { it.copy(schedule = MedicationSchedule(rows), lastTakenAt = at("2026-12-23T08:00")) }
        val now = at("2026-12-23T09:00")
        fun rings(medication: Medication) = plan(listOf(medication), now).map { clock(it.ringsAt) }
        assertEquals("not two days after the last dose", listOf("2026-12-28T08:00"), rings(mixed))
        assertEquals(listOf("2026-12-24T20:00", "2026-12-28T08:00"), rings(mixed.copy(nextDueAt = at("2026-12-24T20:00"))))
        val take = MedicationSettledDose("a", slotAt = at("2026-12-23T08:30"), takenAt = at("2026-12-23T08:30"), isExtra = true)
        val named = mixed.copy(nextDueAt = at("2026-12-24T20:00"))
        assertEquals("a take does not move it", named.nextDueAt, MedicationNextDose.settling(named, listOf(take), timeZone = berlin, now = now).nextDueAt)
    }

    /** Every third day from the last dose at eight, and every day at half past twelve at night. The server names the nearer one. */
    @Test
    fun `beside a nearer dose of another plan the one counted from the last dose rings all the same, each by its own plan`() {
        val night = TimeOfDay(0, 30)
        val counted = ScheduleEntry(cadence = Cadence.Rolling(3), timesOfDay = listOf(morning), windowStart = morning, reminderGraceMinutes = 240)
        val daily = ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(night), windowStart = night, reminderGraceMinutes = 30)
        val both = medication("a", times = arrayOf(morning)) { it.copy(schedule = MedicationSchedule(listOf(counted, daily)), nextDueAt = at("2026-12-24T00:30")) }
        fun rings(vararg slots: String) =
            DoseAlarmPlan.plan(listOf(both), at("2026-12-23T22:00"), berlin, berlin, named = listOf(NamedDoses("a", both.schedule, slots.map(::at))))
                .map { clock(it.ringsAt) to Duration.between(it.ringsAt, it.closesAt).toMinutes() }
        val nights = listOf("2026-12-24T00:30" to 30L, "2026-12-25T00:30" to 30L)
        assertEquals("nobody has named it", nights, rings())
        assertEquals(listOf(nights[0], "2026-12-24T08:00" to 240L, nights[1]), rings("2026-12-24T00:30", "2026-12-24T08:00", "2026-12-25T00:30"))
    }

    @Test
    fun `the server's own time is booked as it stands, wherever the phone is`() {
        val next = Instant.parse("2026-12-24T07:00:00Z")
        val rolling = medication("a", Cadence.Rolling(intervalDays = 7), morning) { it.copy(nextDueAt = next) }
        val newYork = ZoneId.of("America/New_York")
        val alarm = DoseAlarmPlan.plan(listOf(rolling), Instant.parse("2026-12-23T07:00:00Z"), newYork, berlin).first()
        assertEquals("it rings at eight there", "2026-12-24T14:00", clock(alarm.occurrence))
        assertEquals(next, alarm.booking(newYork, berlin).scheduledFor)
        assertEquals("rung hours after its moment, the server is told which one is meant", next, alarm.booking(newYork, berlin).pin)
        assertEquals("at home it finds it by itself", null, plan(listOf(rolling), Instant.parse("2026-12-23T07:00:00Z")).first().booking(berlin, berlin).pin)
    }

    /** 14:00 in Berlin is 08:00 in New York. The server's next dose is the afternoon, and the morning still has to be booked. */
    @Test
    fun `a daily dose that falls on the server's next one by chance is not it`() {
        val newYork = ZoneId.of("America/New_York")
        val daily = medication("a", times = arrayOf(morning, TimeOfDay(14, 0), evening)) { it.copy(nextDueAt = at("2026-12-23T14:00")) }
        val now = at("2026-12-23T12:30")
        val first = DoseAlarmPlan.plan(listOf(daily), now, newYork, berlin).first()
        assertEquals("2026-12-23T14:00", clock(first.occurrence))
        assertEquals("the slot of the morning", at("2026-12-23T08:00"), first.booking(newYork, berlin).pin)
        val afterwards = DoseAlarmPlan.plan(listOf(daily), now, newYork, berlin, resolved = listOf(ResolvedSlot("a", first.booking(newYork, berlin).scheduledFor)))
        assertEquals("the afternoon still rings, at 14:00 there", "2026-12-23T20:00", clock(afterwards.first().occurrence))
    }

    @Test
    fun `one hint at a time, the one to settle first`() {
        val flags = listOf(true, false)
        val found = mutableMapOf<ReminderAccess.Obstacle?, Int>()
        for (shows in flags) for (doses in flags) for (onTime in flags) for (restricted in flags) {
            val access = ReminderAccess(showsNotifications = shows, showsDoses = doses, ringsOnTime = onTime, isBatteryRestricted = restricted)
            val expected = when {
                !shows -> ReminderAccess.Obstacle.notificationsOff
                !doses -> ReminderAccess.Obstacle.dosesOff
                restricted -> ReminderAccess.Obstacle.batteryRestricted
                !onTime -> ReminderAccess.Obstacle.notOnTime
                else -> null
            }
            assertEquals("$access", expected, access.obstacle)
            assertEquals(shows && doses, access.delivers)
            found.merge(access.obstacle, 1, Int::plus)
        }
        assertEquals(mapOf(ReminderAccess.Obstacle.notificationsOff to 8, ReminderAccess.Obstacle.dosesOff to 4, ReminderAccess.Obstacle.batteryRestricted to 2, ReminderAccess.Obstacle.notOnTime to 1, null to 1), found)
        val critical = ReminderAccess(showsNotifications = true, showsDoses = true, ringsOnTime = true, isBatteryRestricted = false, showsCriticalDoses = false)
        assertEquals(ReminderAccess.Obstacle.dosesOff, critical.obstacle)
        assertFalse(critical.delivers)
        val silent = critical.copy(showsCriticalDoses = true, silencesCriticalDoses = true)
        assertEquals(ReminderAccess.Obstacle.criticalSilent, silent.obstacle)
        assertTrue("shown all the same", silent.delivers)
        assertFalse(MedicationReminderDeliveryPolicy.hasReminderTimes(medication("a", Cadence.AsNeeded, morning)))
        assertTrue(MedicationReminderDeliveryPolicy.hasReminderTimes(medication("a", times = arrayOf(morning))))
    }
}

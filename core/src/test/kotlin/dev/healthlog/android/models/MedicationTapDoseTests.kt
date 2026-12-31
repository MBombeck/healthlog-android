package dev.healthlog.android.models

import dev.healthlog.android.models.MedicationTapDose.Ask
import dev.healthlog.android.models.MedicationTapDose.Dose
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.screens.medications.ActiveMedicationsSection
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** `MedicationTapDoseTests`, with the rule that a dose that is due goes first. */
class MedicationTapDoseTests {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(time: String): Instant = LocalDateTime.parse(time).atZone(berlin).toInstant()

    private fun row(slot: Instant, status: IntakeStatus = IntakeStatus.pending, state: String? = null) = MedicationIntake(
        id = "$slot", medicationId = "m1", scheduledAt = slot, status = status, doseState = state?.let { ServerDoseState(state = it, slotInstant = slot) },
    )

    private fun tap(now: Instant, vararg rows: MedicationIntake) = MedicationTapDose.resolve("m1", rows.toList(), now)

    @Test
    fun `at 00 10 it is last evening's dose, and once that is done tonight's is asked about`() {
        val late = row(at("2026-12-24T23:30"))
        val tonight = row(at("2026-12-25T23:30"))
        val now = at("2026-12-25T00:10")
        assertEquals(Dose(late), tap(now, tonight, late))
        assertEquals(Ask(tonight), tap(now, tonight))
        assertEquals(Ask(tonight), tap(now, tonight, row(late.scheduledAt, IntakeStatus.taken)))
        assertEquals(Ask(tonight), tap(now, tonight, row(late.scheduledAt, IntakeStatus.skipped)))
    }

    @Test
    fun `an open evening and the morning to come each in its time`() {
        val evening = row(at("2026-12-24T22:00"))
        val morning = row(at("2026-12-25T08:00"))
        assertEquals(Dose(evening), tap(at("2026-12-25T00:10"), evening, morning))
        assertEquals("half an hour ahead and nearer", Dose(morning), tap(at("2026-12-25T07:30"), evening, morning))
        assertEquals("the evening's window has closed, its row is gone", Ask(morning), tap(at("2026-12-25T01:30"), morning))
    }

    @Test
    fun `a forgotten dose goes first, however late, until the next one is due itself and nearer`() {
        val morning = row(at("2026-12-25T08:00"))
        fun assertMeans(expected: String, other: String, vararg times: String) = times.forEach {
            assertEquals("08:00 and $other at $it", Dose(row(at("2026-12-25T$expected"))), tap(at("2026-12-25T$it"), row(at("2026-12-25T$other")), morning))
        }
        assertMeans("08:00", other = "12:00", "10:30", "10:59")
        assertMeans("12:00", other = "12:00", "11:00", "11:05", "11:30")
        assertMeans("08:00", other = "14:00", "11:30", "12:30")
        assertMeans("14:00", other = "14:00", "13:05")
        assertMeans("08:00", other = "18:00", "12:30")
        assertMeans("08:00", other = "20:00", "14:30")
    }

    @Test
    fun `within the hour the nearer one, at the same distance the one that is due`() {
        val eight = row(at("2026-12-25T08:00"))
        val nine = row(at("2026-12-25T09:00"))
        assertEquals(Dose(eight), tap(at("2026-12-25T08:29"), eight, nine))
        assertEquals(Dose(eight), tap(at("2026-12-25T08:30"), eight, nine))
        assertEquals(Dose(nine), tap(at("2026-12-25T08:31"), eight, nine))
    }

    @Test
    fun `of several that are due the latest`() {
        val rows = listOf("08:00", "12:00", "20:00").map { row(at("2026-12-25T$it")) }.toTypedArray()
        assertEquals(Dose(rows[1]), tap(at("2026-12-25T13:00"), *rows))
        assertEquals(Dose(rows[2]), tap(at("2026-12-25T20:30"), *rows))
    }

    @Test
    fun `with none due the next one up to six hours ahead, and past that the form`() {
        val evening = row(at("2026-12-25T20:00"))
        assertEquals(Dose(evening), tap(at("2026-12-25T14:01"), evening))
        assertEquals(Dose(evening), tap(at("2026-12-25T14:00"), evening))
        assertEquals(Ask(evening), tap(at("2026-12-25T13:59"), evening))
        assertEquals(null, tap(at("2026-12-25T13:59"), evening).recorded)
        assertEquals(evening, tap(at("2026-12-25T13:59"), evening).named)
    }

    @Test
    fun `the form and a write end at the same six hours`() {
        val slot = at("2026-12-25T20:00")
        val slots = IntakeSlotAttribution.DaySlots.Known(listOf(IntakeSlotAttribution.DaySlot(slot, TimeOfDay(20, 0))))
        fun form(now: Instant) = IntakeSlotAttribution.resolve(takenAt = now, daySlots = slots, skipped = false, countNear = true).forceSlotInstant
        val near = at("2026-12-25T14:01")
        val far = at("2026-12-25T13:59")
        assertEquals(slot to DoseTakeRule.Binding.pinned, form(near) to DoseTakeRule.binding(slot = slot, takenAt = near))
        assertEquals(null to DoseTakeRule.Binding.extraDose, form(far) to DoseTakeRule.binding(slot = slot, takenAt = far))
    }

    /** The form is another way to the same dose. */
    @Test
    fun `the form names the dose the button names, at any minute of the day`() {
        val calendar = Calendar(berlin)
        fun slots(vararg times: String) = times.map { at(it) }.map { IntakeSlotAttribution.DaySlot(it, TimeOfDay(it.atZone(berlin).hour, it.atZone(berlin).minute)) }
        fun form(now: Instant, open: List<IntakeSlotAttribution.DaySlot>, skipped: Boolean = false): IntakeSlotAttribution {
            val known = IntakeSlotAttribution.DaySlots.Known(IntakeSlotAttribution.inReach(open, now, calendar))
            return IntakeSlotAttribution.resolve(takenAt = now, daySlots = known, skipped = skipped, countNear = true)
        }
        val open = slots("2026-12-25T08:00", "2026-12-25T18:00")
        for (minute in 0 until 24 * 60) {
            val now = at("2026-12-25T00:00").plusSeconds(minute * 60L)
            val button = tap(now, *open.map { row(it.instant) }.toTypedArray())
            assertEquals("$now", button.recorded?.scheduledAt, form(now, open).countedSlot?.instant)
            assertEquals("$now", button.recorded?.scheduledAt, (form(now, open, skipped = true) as? IntakeSlotAttribution.Skip)?.slot?.instant)
        }
        for ((time, slot) in listOf("13:30" to "08:00", "14:30" to "08:00", "16:30" to "08:00", "17:05" to "18:00")) {
            assertEquals(time, at("2026-12-25T$slot"), form(at("2026-12-25T$time"), open).countedSlot?.instant)
        }
        assertEquals("08:00 is done", at("2026-12-25T18:00"), form(at("2026-12-25T14:30"), slots("2026-12-25T18:00")).forceSlotInstant)

        val nights = slots("2026-12-24T23:30", "2026-12-25T23:30")
        assertEquals(at("2026-12-24T23:30"), form(at("2026-12-25T00:10"), nights).scheduledFor)
        assertEquals("six hours back into the evening", at("2026-12-24T23:30"), form(at("2026-12-25T05:30"), nights).forceSlotInstant)
        assertEquals("and no further", null, form(at("2026-12-25T05:31"), nights).countedSlot)
        assertEquals("shortly before midnight the one after it", at("2026-12-25T00:10"), form(at("2026-12-24T23:50"), slots("2026-12-25T00:10")).scheduledFor)
    }

    @Test
    fun `without a row the open slots of the server go by the same rule`() {
        fun booked(now: String, vararg slots: String) = ActiveMedicationsSection.resolveAdHocScheduledFor(
            medication("23:30"), at(now), berlin, slots.map { IntakeSlotAttribution.DaySlot(at(it), TimeOfDay(23, 30)) },
        )
        assertEquals(at("2026-12-24T23:30"), booked("2026-12-25T00:10", "2026-12-24T23:30", "2026-12-25T23:30"))
        assertEquals("its window has closed", at("2026-12-25T23:30"), booked("2026-12-25T04:30", "2026-12-24T23:30", "2026-12-25T23:30"))
        assertEquals("none open", at("2026-12-25T04:30"), booked("2026-12-25T04:30"))
    }

    /** Early in the morning last evening's goes first while it can still be taken, on the card and in the form. */
    @Test
    fun `past its time last evening's stands behind this morning's, and counts where there is no other`() {
        val calendar = Calendar(berlin)
        fun slot(at: String, state: String, medication: Medication, now: String) = IntakeSlotAttribution.openDaySlots(
            listOf(MedicationDoseHistoryRow(kind = "slot", at = at(at), timeOfDay = at.takeLast(5), statusRaw = "missed", stateRaw = state)),
        ) { if (it.at < at("2026-12-25T00:00")) IntakeSlotAttribution.eveningYieldsAfter(it, medication, berlin, at(now)) else null }.single()

        /** The evening's row as the server calls it at [now], taken at [takenAt]: what the form means and what the card does. */
        fun meant(now: String, evening: String, vararg times: String, takenAt: String = now): Pair<Instant?, Instant?> {
            val medication = medication(*times)
            val slots = listOf(slot("2026-12-24T23:00", evening, medication, now)) + times.map { slot("2026-12-25T$it", "upcoming", medication, now) }
            val reach = IntakeSlotAttribution.inReach(slots, at(takenAt), calendar)
            val forms = listOf(false, true).map { skipped ->
                val form = IntakeSlotAttribution.resolve(at(takenAt), IntakeSlotAttribution.DaySlots.Known(reach), skipped = skipped, countNear = true)
                form.scheduledFor ?: form.forceSlotInstant
            }
            assertEquals("skipped means the same dose", forms[0], forms[1])
            return forms[0] to ActiveMedicationsSection.resolveAdHocScheduledFor(medication, at(takenAt), berlin, reach)
        }
        val evening = at("2026-12-24T23:00")
        val morning = at("2026-12-25T07:00")
        assertEquals(evening to evening, meant("2026-12-25T02:59", "overdue", "07:00", "23:00"))
        assertEquals("still open at the server", evening to evening, meant("2026-12-25T05:00", "overdue", "07:00", "23:00"))
        assertEquals("missed", morning to morning, meant("2026-12-25T05:00", "missed", "07:00", "23:00"))
        assertEquals("a server without the word", morning to morning, meant("2026-12-25T05:00", "", "07:00", "23:00"))
        assertEquals("entered later for two", evening, meant("2026-12-25T05:00", "missed", "07:00", "23:00", takenAt = "2026-12-25T02:00").first)
        assertEquals("open now, so open then", evening, meant("2026-12-25T05:00", "overdue", "07:00", "23:00", takenAt = "2026-12-25T04:30").first)
        assertEquals("four hours to the minute", evening, meant("2026-12-25T12:00", "missed", "07:00", "23:00", takenAt = "2026-12-25T03:00").first)
        assertEquals("and no longer", morning, meant("2026-12-25T12:00", "missed", "07:00", "23:00", takenAt = "2026-12-25T03:01").first)
        assertEquals("no other one", evening, meant("2026-12-25T04:30", "missed", "23:00").first)
    }

    /** The state of the ledger is the one of now, not of the time that was entered. */
    @Test
    fun `entered at noon for ten past midnight it is last evening's dose`() {
        val now = at("2026-12-25T12:00")
        fun form(medication: Medication, takenAt: String, missedAfter: Instant? = null): Instant? {
            val rows = listOf("2026-12-24T23:30", "2026-12-25T08:00").map {
                MedicationDoseHistoryRow(kind = "slot", at = at(it), timeOfDay = it.takeLast(5), statusRaw = "missed", stateRaw = "missed")
            }
            val slots = IntakeSlotAttribution.openDaySlots(rows) {
                if (it.at < at("2026-12-25T00:00")) IntakeSlotAttribution.eveningYieldsAfter(it, medication, berlin, now, missedAfter) else null
            }
            val form = IntakeSlotAttribution.resolve(at(takenAt), IntakeSlotAttribution.DaySlots.Known(slots), skipped = false, countNear = true)
            return form.scheduledFor ?: form.forceSlotInstant
        }
        val evening = at("2026-12-24T23:30")
        val morning = at("2026-12-25T08:00")
        val daily = medication("08:00", "23:30")
        assertEquals(evening, form(daily, "2026-12-25T00:10"))
        assertEquals("missed by then", morning, form(daily, "2026-12-25T04:30"))
        assertEquals("the server's own moment", evening, form(daily, "2026-12-25T04:30", missedAfter = at("2026-12-25T05:00")))
        assertEquals(morning, form(daily, "2026-12-25T02:30", missedAfter = at("2026-12-25T02:00")))
        assertEquals("one that comes seldom stays open", evening, form(medication("08:00", "23:30", cadence = Cadence.Rolling(3)), "2026-12-25T04:30"))
    }

    @Test
    fun `the server's own moment in the history is the word on any time entered`() {
        fun yields(missedAfter: String?, state: String) = IntakeSlotAttribution.eveningYieldsAfter(
            MedicationDoseHistoryRow(
                kind = "slot", at = at("2026-12-24T23:00"), timeOfDay = "23:00", statusRaw = "missed", stateRaw = state, missedAfter = missedAfter?.let(::at),
            ),
            medication("07:00", "23:00"), berlin, now = at("2026-12-25T05:00"),
        )
        assertEquals(at("2026-12-25T02:00"), yields("2026-12-25T02:00", "missed"))
        assertEquals("not the state of now", at("2026-12-25T02:00"), yields("2026-12-25T02:00", "overdue"))
        assertEquals("an older server", at("2026-12-25T03:00"), yields(null, "missed"))
        assertEquals(at("2026-12-25T05:00"), yields(null, "overdue"))
    }

    /** Forward a skip goes as far as a take, except for the very dose somebody came to skip. */
    @Test
    fun `a skip reaches six hours ahead, and the dose it was opened for however far`() {
        val slot = IntakeSlotAttribution.DaySlot(at("2026-12-25T18:00"), TimeOfDay(18, 0))
        fun skip(now: String, cameFor: IntakeSlotAttribution.DaySlot? = null, known: IntakeSlotAttribution.DaySlots = IntakeSlotAttribution.DaySlots.Known(listOf(slot))) =
            IntakeSlotAttribution.resolve(at(now), known, skipped = true, countNear = true, cameFor = cameFor)
        assertEquals(slot.instant, skip("2026-12-25T12:00").scheduledFor)
        assertEquals(IntakeSlotAttribution.NoSlot, skip("2026-12-25T11:59"))
        assertEquals(slot.instant, skip("2026-12-25T08:00", cameFor = slot).scheduledFor)
        assertEquals("nobody could be asked", slot.instant, skip("2026-12-25T08:00", cameFor = slot, known = IntakeSlotAttribution.DaySlots.Unknown).scheduledFor)
        val taken = IntakeSlotAttribution.resolve(at("2026-12-25T08:00"), IntakeSlotAttribution.DaySlots.Known(listOf(slot)), skipped = false, countNear = true, cameFor = slot)
        assertEquals("taken so early it is an extra one", IntakeSlotAttribution.Extra(near = null), taken)
    }

    /** How long somebody wants to be reminded is not how long a dose can be taken. */
    @Test
    fun `a longer reminder keeps no missed dose in front`() {
        val medication = medication("07:00", "23:00").let { medication ->
            medication.copy(schedule = MedicationSchedule(entries = medication.schedule.entries.map { it.copy(reminderGraceMinutes = 480) }))
        }
        assertEquals(at("2026-12-25T03:00"), until("2026-12-24T23:00", medication))
        val slots = listOf("2026-12-24T23:00", "2026-12-25T07:00", "2026-12-25T23:00").map { IntakeSlotAttribution.DaySlot(at(it), TimeOfDay(0, 0)) }
        assertEquals(at("2026-12-25T07:00"), ActiveMedicationsSection.resolveAdHocScheduledFor(medication, at("2026-12-25T05:00"), berlin, slots))
    }

    @Test
    fun `a missed dose of the same day is meant as before`() {
        val slots = listOf(8, 18).map { IntakeSlotAttribution.DaySlot(at("2026-12-25T%02d:00".format(it)), TimeOfDay(it, 0)) }
        val form = IntakeSlotAttribution.resolve(at("2026-12-25T14:30"), IntakeSlotAttribution.DaySlots.Known(slots), skipped = false, countNear = true)
        assertEquals(at("2026-12-25T08:00"), form.forceSlotInstant)
    }

    /** A slot from before the medication was entered is nothing anyone forgot. */
    @Test
    fun `a dose from before the medication was entered stands behind the planned ones`() {
        val slots = listOf(8, 18).map { IntakeSlotAttribution.DaySlot(at("2026-12-25T%02d:00".format(it)), TimeOfDay(it, 0)) }
        val entered = at("2026-12-25T16:00")
        fun form(now: String, skipped: Boolean = false, createdAt: Instant? = entered) = IntakeSlotAttribution.resolve(
            at(now), IntakeSlotAttribution.DaySlots.Known(slots), skipped = skipped, countNear = true, createdAt = createdAt,
        )
        val evening = at("2026-12-25T18:00")
        assertEquals(evening, form("2026-12-25T16:05").forceSlotInstant)
        assertEquals(evening, form("2026-12-25T16:05", skipped = true).scheduledFor)
        assertEquals("entered long ago", at("2026-12-25T08:00"), form("2026-12-25T16:05", createdAt = at("2026-01-01T00:00")).forceSlotInstant)
        assertEquals("filed later for its time", at("2026-12-25T08:00"), form("2026-12-25T08:10").scheduledFor)
        val noon = listOf(12, 18).map { IntakeSlotAttribution.DaySlot(at("2026-12-25T%02d:00".format(it)), TimeOfDay(it, 0)) }
        assertEquals("12:00, though 18:00 is within six hours", at("2026-12-25T12:00"), IntakeSlotAttribution.meantSlot(at("2026-12-25T12:05"), noon, entered)?.instant)

        // No planned one within six hours: the earlier one after all, late, and with the switch to an extra dose.
        val morning = at("2026-12-25T08:00")
        for (open in listOf(slots.take(1), slots.take(1) + IntakeSlotAttribution.DaySlot(at("2026-12-25T23:30"), TimeOfDay(23, 30)))) {
            fun alone(skipped: Boolean, countNear: Boolean) = IntakeSlotAttribution.resolve(
                at("2026-12-25T16:05"), IntakeSlotAttribution.DaySlots.Known(open), skipped = skipped, countNear = countNear, createdAt = entered,
            )
            assertEquals(morning, alone(skipped = false, countNear = true).forceSlotInstant)
            assertEquals("switched off", morning, (alone(skipped = false, countNear = false) as IntakeSlotAttribution.Extra).near?.instant)
            assertEquals(morning, alone(skipped = true, countNear = true).scheduledFor)
        }

        val medication = medication("08:00", "18:00").copy(createdAt = entered)
        assertEquals("a tap", evening, ActiveMedicationsSection.resolveAdHocScheduledFor(medication, at("2026-12-25T16:05"), berlin, slots))
    }

    /** 08:00 was taken a minute late, and nobody can be asked at noon. */
    @Test
    fun `without the server a dose that is settled is not booked again`() {
        val now = at("2026-12-25T12:00")
        val done = MedicationSettledDose("m1", slotAt = at("2026-12-25T08:00"), takenAt = at("2026-12-25T08:01"))
        fun booked(vararg times: String) = ActiveMedicationsSection.resolveAdHocScheduledFor(medication(*times), now, berlin, settled = listOf(done))
        assertEquals("none is left, so the form is asked", now, booked("08:00"))
        assertEquals(at("2026-12-25T14:00"), booked("08:00", "14:00"))
    }

    @Test
    fun `a dose taken, skipped or missed is not meant, a snoozed one is`() {
        val slot = at("2026-12-25T08:00")
        val now = at("2026-12-25T08:20")
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped, IntakeStatus.missed)) assertEquals(MedicationTapDose.None, tap(now, row(slot, status)))
        assertEquals(MedicationTapDose.None, tap(now, row(slot, state = "taken")))
        assertNotNull(tap(now, row(slot, IntakeStatus.snoozed)).recorded)
        assertEquals(MedicationTapDose.None, MedicationTapDose.resolve("m2", listOf(row(slot)), now))
    }

    @Test
    fun `on both nights the clocks change the distance is real time`() {
        val autumn = row(at("2026-10-24T23:30"))
        val autumnNight = row(at("2026-10-25T23:30"))
        assertEquals(Dose(autumn), tap(autumn.scheduledAt.plusSeconds(4 * 3600), autumn, autumnNight))
        val spring = row(at("2027-03-27T23:30"))
        val springNight = row(at("2027-03-28T23:30"))
        assertEquals(Dose(spring), tap(at("2027-03-28T04:10"), spring, springNight))
        assertEquals(Ask(springNight), tap(at("2027-03-28T04:10"), springNight))
    }

    // MARK: - Until when a take counts

    private fun medication(vararg times: String, cadence: Cadence = Cadence.Daily) = Medication(
        id = "m1", name = "Lisinopril", dose = "10 mg", active = true, createdAt = at("2026-01-01T00:00"),
        schedule = MedicationSchedule(
            entries = times.map { ScheduleEntry(windowStart = checkNotNull(TimeOfDay.parse(it)), timesOfDay = listOf(checkNotNull(TimeOfDay.parse(it))), cadence = cadence) },
        ),
    )

    private fun until(slot: String, medication: Medication, status: IntakeStatus = IntakeStatus.pending) =
        MedicationTapDose.takeableUntil(row(at(slot), status), medication, berlin, at("2026-12-25T00:10"))

    @Test
    fun `four hours, and never into the hour before the next dose`() {
        assertEquals(at("2026-12-25T03:30"), until("2026-12-24T23:30", medication("23:30")))
        assertEquals(at("2026-12-25T01:00"), until("2026-12-24T23:30", medication("23:30", "02:00")))
        assertEquals("no time of the plan", at("2026-12-25T01:00"), until("2026-12-24T19:00", medication("23:30")))
    }

    @Test
    fun `the server's own word wins`() {
        val said = row(at("2026-12-24T23:30")).copy(doseState = ServerDoseState(state = "overdue", missedAfter = at("2026-12-25T05:00")))
        assertEquals(at("2026-12-25T05:00"), MedicationTapDose.takeableUntil(said, medication("23:30"), berlin, at("2026-12-25T00:10")))
    }

    /** The server's `cadence-family.ts`. The weekdays of the older field were taken for a daily plan, and a weekly dose went after four hours. */
    @Test
    fun `days in a row are taken by the hour, days apart by the day`() {
        val (monday, weekend) = setOf(Weekday.mon) to setOf(Weekday.sat, Weekday.sun)
        val apart = setOf(Weekday.mon, Weekday.wed, Weekday.fri)
        val workdays = apart + Weekday.tue + Weekday.thu
        val days = listOf(
            Cadence.Legacy(monday, 1), Cadence.Legacy(apart, 1), Cadence.Legacy(monday, 2), Cadence.Legacy(weekend, 2), Cadence.Weekdays(monday), Cadence.Weekdays(apart),
            Cadence.EveryNWeeks(2, monday), Cadence.EveryNWeeks(2, weekend), Cadence.Rolling(2), Cadence.Monthly(1),
        )
        val hours = listOf(
            Cadence.Daily, Cadence.Legacy(null, 1), Cadence.Legacy(workdays, 1), Cadence.Legacy(weekend, 1), Cadence.Weekdays(workdays), Cadence.Weekdays(weekend),
            Cadence.EveryNWeeks(2, workdays), Cadence.Rolling(1), Cadence.OneShot,
        )
        assertEquals(emptyList<Cadence>(), days.filterNot(MedicationTapDose::isSparse))
        assertEquals(emptyList<Cadence>(), hours.filter(MedicationTapDose::isSparse))
    }
}

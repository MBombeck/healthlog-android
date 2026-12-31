package dev.healthlog.android.models

import dev.healthlog.android.services.MedicationReminderCompletion
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one rule for the next dose: a dose that is taken or skipped is never it, whatever the list still says. */
class MedicationNextDoseTests {
    private val berlin = ZoneId.of("Europe/Berlin")

    /** December 2026 on Berlin's clock; day 34 is 3 January. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Instant =
        ZonedDateTime.of(2026, 12, 1, hour, minute, 0, 0, berlin).plusDays(day - 1L).toInstant()

    private fun medication(
        vararg times: TimeOfDay = arrayOf(TimeOfDay(20, 0)),
        cadence: Cadence = Cadence.Daily,
        nextDueAt: Instant? = null,
        overdue: Boolean = false,
        lastTakenAt: Instant? = null,
        todayEventCount: Int? = null,
        oneShot: Boolean = false,
    ) = Medication(
        id = "m1", name = "Ramipril", dose = "5 mg",
        schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = cadence, timesOfDay = times.toList(), windowStart = times.first()))),
        lastTakenAt = lastTakenAt, todayEventCount = todayEventCount, oneShot = oneShot, createdAt = at(1, 0),
        nextDueAt = nextDueAt, nextDueOverdue = overdue,
    )

    private fun dose(slot: Instant, taken: Instant? = null, wasTaken: Boolean = true, extra: Boolean = false, of: String = "m1") =
        MedicationSettledDose(medicationId = of, slotAt = slot, takenAt = taken, wasTaken = wasTaken, isExtra = extra)

    private fun next(medication: Medication, now: Instant, vararg doses: MedicationSettledDose, currentDose: ComplianceCurrentDose? = null) =
        MedicationNextDose.next(medication, currentDose, doses.toList(), timeZone = berlin, now = now, serverNamesDose = true)

    private fun settling(medication: Medication, now: Instant, doses: List<MedicationSettledDose> = emptyList(), openSlots: List<Instant> = emptyList()) =
        MedicationNextDose.settling(medication, doses, openSlots, timeZone = berlin, now = now)

    // MARK: Taken early

    @Test
    fun `20-00 taken at 19-20, the next dose is tomorrow with any answer of the server`() {
        val now = at(25, 19, 20)
        for (nextDueAt in listOf(at(25, 20), at(26, 20), null)) {
            assertEquals("$nextDueAt", at(26, 20), next(medication(nextDueAt = nextDueAt), now, dose(at(25, 20), taken = now)))
        }
    }

    @Test
    fun `a dose the list of today and the ledger both hold counts once`() {
        val now = at(25, 19, 20)
        val twice = settling(medication(nextDueAt = at(25, 20), todayEventCount = 0), now, listOf(dose(at(25, 20), taken = now), dose(at(25, 20))))
        assertEquals(1, twice.todayEventCount)
    }

    @Test
    fun `a skip counts, a dose of another medication does not`() {
        val now = at(25, 19, 20)
        val list = medication(nextDueAt = at(25, 20))
        assertEquals(at(26, 20), next(list, now, dose(at(25, 20), wasTaken = false)))
        assertEquals(at(25, 20), next(list, now, dose(at(25, 20), of = "m2")))
    }

    @Test
    fun `the server's word stands before the plan of the phone`() {
        val now = at(25, 19)
        assertEquals(at(26, 20), next(medication(nextDueAt = at(26, 20)), now))
        assertEquals(at(25, 20), next(medication(), now))
    }

    // MARK: Several a day

    @Test
    fun `three a day, only the dose that is done is passed over`() {
        val list = medication(TimeOfDay(8, 0), TimeOfDay(14, 0), TimeOfDay(20, 0), nextDueAt = at(25, 14))
        val now = at(25, 13, 30)
        assertEquals(at(25, 20), next(list, now, dose(at(25, 14), taken = now)))
        assertEquals(at(25, 14), next(list, now, dose(at(25, 8))))
        assertEquals(at(26, 8), next(list, now, dose(at(25, 14), taken = now), dose(at(25, 20), taken = now)))
    }

    @Test
    fun `two doses four minutes apart, one take settles one of them`() {
        val list = medication(TimeOfDay(20, 0), TimeOfDay(20, 4), nextDueAt = at(25, 20))
        val now = at(25, 19, 20)
        assertEquals(at(25, 20, 4), next(list, now, dose(at(25, 20), taken = now)))
        assertEquals(at(25, 20), next(list, now, dose(at(25, 20, 4), taken = now)))
    }

    @Test
    fun `a slot that moved by a few minutes is still the same dose`() {
        val now = at(25, 19, 20)
        val list = medication(nextDueAt = at(25, 20))
        assertEquals(at(26, 20), next(list, now, dose(at(25, 20, 3), taken = now)))
        assertEquals(at(25, 20), next(list, now, dose(at(25, 20, 6), taken = now)))
    }

    // MARK: Extra dose

    /** Beside a dose that was taken the server keeps a skip as an entry of its own, with no slot and no state. */
    @Test
    fun `a skip on no slot answers no dose near it`() {
        val now = at(25, 20, 10)
        fun skip(state: ServerDoseState?) =
            MedicationIntake(id = "s", medicationId = "m1", scheduledAt = at(25, 19, 57), status = IntakeStatus.skipped, doseState = state)
        val free = skip(null)
        val list = medication(TimeOfDay(20, 0), TimeOfDay(21, 0), nextDueAt = at(25, 20), overdue = true)
        fun next(row: MedicationIntake) = settling(list, now, listOfNotNull(MedicationSettledDose.of(row))).nextDueAt
        assertEquals(at(25, 20), next(free))
        assertEquals("one with its slot does", at(25, 21), next(skip(ServerDoseState(state = "skipped", slotInstant = at(25, 20)))))
        assertEquals("one a phone wrote on the slot itself does", at(25, 21), next(free.copy(scheduledAt = at(25, 20))))
        fun silences(row: MedicationIntake) = MedicationReminderCompletion.occurrenceIsResolved("m1", at(25, 20), MedicationReminderCompletion.resolvedSlots(listOf(row)), berlin, berlin)
        assertFalse("its reminder still rings", silences(free))
        assertTrue(silences(free.copy(scheduledAt = at(25, 20))))
    }

    @Test
    fun `an extra dose stands for no slot, three minutes before it too`() {
        val list = medication(nextDueAt = at(25, 20))
        for (moment in listOf(at(25, 14, 30), at(25, 19, 57))) {
            assertEquals(at(25, 20), next(list, moment, dose(moment, taken = moment, extra = true)))
        }
        // Entered for exactly 20:00 it is that dose, as on the server.
        assertEquals(at(26, 20), next(list, at(25, 19, 59), dose(at(25, 20), taken = at(25, 20), extra = true)))
    }

    @Test
    fun `a row filed under the moment of its take names no slot, one the server bound does`() {
        val moment = at(25, 19, 57)
        val row = MedicationIntake(id = "a", medicationId = "m1", scheduledAt = moment, takenAt = moment, status = IntakeStatus.taken)
        assertTrue(checkNotNull(MedicationSettledDose.of(row)).isExtra)
        val bound = checkNotNull(MedicationSettledDose.of(row.copy(doseState = ServerDoseState(state = "taken", slotInstant = at(25, 20)))))
        assertFalse(bound.isExtra)
        assertEquals(at(25, 20), bound.slotAt)
        assertNull(MedicationSettledDose.of(row.copy(takenAt = null, status = IntakeStatus.pending)))
    }

    // MARK: Undo

    @Test
    fun `taken back, the slot is the next dose again, also under a list that already moved on`() {
        val now = at(25, 19, 25)
        assertEquals(at(25, 20), next(medication(nextDueAt = at(25, 20)), now))
        val moved = medication(nextDueAt = at(26, 20))
        assertEquals(at(25, 20), settling(moved, now, openSlots = listOf(at(25, 20))).nextDueAt)
        val done = settling(moved, now, listOf(dose(at(25, 20), taken = now)), openSlots = listOf(at(25, 20)))
        assertEquals("an open row that is itself settled opens nothing", at(26, 20), done.nextDueAt)
    }

    // MARK: Overdue

    @Test
    fun `overdue by an old answer, the dose taken since is neither overdue nor next`() {
        val now = at(25, 20, 40)
        val list = medication(nextDueAt = at(25, 20), overdue = true, todayEventCount = 0)
        assertEquals(at(25, 20), next(list, now))
        assertEquals(MedicationWindowStatus.late, MedicationWindowStatus.serverOverdueFallback(list, now))
        val settled = settling(list, now, listOf(dose(at(25, 20), taken = now)))
        assertEquals(at(26, 20), settled.nextDueAt)
        assertFalse(settled.hasOpenOverdueDose)
        assertFalse(settled.isServerFlaggedOverdueSlot(at(25, 20)))
        assertEquals(now, settled.lastTakenAt)
        assertEquals(1, settled.todayEventCount)
        assertNull(MedicationWindowStatus.serverOverdueFallback(settled, now))
        assertNull(MedicationWindowStatus.reduce(settled, now = now, timeZone = berlin))
    }

    // MARK: The server's current dose

    @Test
    fun `the current dose of the compliance block is checked as well`() {
        val now = at(25, 20, 10)
        val list = medication(nextDueAt = at(25, 20))
        val current = ComplianceCurrentDose(targetAt = at(25, 20))
        assertEquals(at(25, 20), next(list, now, currentDose = current))
        assertEquals(at(26, 20), next(list, now, dose(at(25, 20), taken = now), currentDose = current))
        assertEquals(at(26, 20), next(medication(), now, dose(at(25, 20), taken = now), currentDose = current))
    }

    @Test
    fun `a date without the flag stands only until the plan's next dose has come`() {
        val list = medication(TimeOfDay(8, 0), TimeOfDay(20, 0), nextDueAt = at(25, 8))
        assertEquals(at(25, 8), next(list, at(25, 8, 30)))
        assertEquals(at(26, 8), next(list, at(25, 20, 30)))
    }

    // MARK: Other rhythms

    @Test
    fun `weekly, taken a day early in the queue, the week after`() {
        // 27 December 2026 is a Sunday.
        val list = medication(TimeOfDay(9, 0), cadence = Cadence.Weekdays(setOf(Weekday.sun)), nextDueAt = at(27, 9))
        val now = at(26, 18)
        assertEquals(at(34, 9), next(list, now, dose(at(27, 9), taken = now)))
    }

    @Test
    fun `every seven days counts on from the take, and from the slot after a skip`() {
        fun list(due: Instant) = medication(TimeOfDay(9, 0), cadence = Cadence.Rolling(7), nextDueAt = due, lastTakenAt = at(13, 9))
        val now = at(18, 18)
        assertEquals(at(25, 9), next(list(at(20, 9)), now, dose(at(20, 9), taken = now)))
        assertEquals(at(27, 9), next(list(at(20, 9)), now, dose(at(20, 9), wasTaken = false)))
        // The server counted from a take this list does not know: the plan goes on from its slot.
        assertEquals(at(28, 9), next(list(at(21, 9)), now, dose(at(21, 9), wasTaken = false)))
    }

    @Test
    fun `a single dose that is taken has no next one`() {
        val now = at(25, 19, 20)
        assertNull(next(medication(nextDueAt = at(25, 20), oneShot = true), now, dose(at(25, 20), taken = now)))
    }

    // MARK: Not in the suite of iOS

    @Test
    fun `after midnight an old answer names nothing of yesterday`() =
        assertEquals(at(26, 20), next(medication(nextDueAt = at(25, 20)), at(26, 0, 10), dose(at(25, 20), taken = at(25, 19, 20))))

    @Test
    fun `the account's clock counts, not the one of the phone`() {
        // 20:00 in Tokyo is noon in Berlin.
        val now = at(25, 11, 30)
        val list = medication(nextDueAt = at(25, 12))
        val next = MedicationNextDose.next(list, null, listOf(dose(at(25, 12), taken = now)), timeZone = ZoneId.of("Asia/Tokyo"), now = now, serverNamesDose = true)
        assertEquals(at(26, 12), next)
    }

    @Test
    fun `the reminder follows the same slots`() {
        val now = at(25, 19, 20)
        fun rings(vararg rows: MedicationIntake) = DoseAlarmPlan.plan(
            listOf(medication(nextDueAt = at(25, 20))), now, deviceTimeZone = berlin, accountTimeZone = berlin,
            resolved = MedicationReminderCompletion.resolvedSlots(rows.toList()),
        ).first().ringsAt
        val taken = MedicationIntake(id = "a", medicationId = "m1", scheduledAt = at(25, 20), takenAt = now, status = IntakeStatus.taken)
        assertEquals(at(25, 20), rings())
        assertEquals("taken early", at(26, 20), rings(taken))
        assertEquals("skipped", at(26, 20), rings(taken.copy(takenAt = null, status = IntakeStatus.skipped)))
        val extra = taken.copy(scheduledAt = at(25, 19, 57), takenAt = at(25, 19, 57))
        assertEquals("an extra dose leaves it", at(25, 20), rings(extra))
    }
}

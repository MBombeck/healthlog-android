package dev.healthlog.android.services

import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the widget reads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = ReminderTestApplication::class)
class NextDoseTest {
    @get:Rule
    val world = ReminderTestWorld()

    private fun next() = world.process().nextDose()

    @Test
    fun `the next one to come, and nothing to take before it rings`() {
        assertNull("nobody has signed in", next())
        world.load(world.process(), world.medication("late", 20), world.medication("early", 9))
        val dose = checkNotNull(next())
        assertEquals("early@${world.at("2026-12-23T09:00").epochSecond}", dose.key)
        assertEquals(world.at("2026-12-23T09:00"), dose.at)
        assertEquals("Secretin", dose.name)
        assertEquals("10 mg", dose.dose)
        assertFalse(dose.isDue)
    }

    @Test
    fun `a dose that rang stays until it is answered, also wiped from the shade`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.swipeAway(world.doseKey("2026-12-23T08:00"))
        world.now("2026-12-23T08:30")
        world.process().rearm(Cause.refresh)
        val due = checkNotNull(next())
        assertTrue(due.isDue)
        assertEquals(world.doseKey("2026-12-23T08:00"), due.key)
        world.ledger.record(ResolvedDose("med-1", slotAt = world.at("2026-12-23T08:00"), takenAt = HLClock.now(), outcome = MedicationIntakeOutcome.taken, origin = ResolvedDose.ownWriteOrigin))
        world.process().rearm(Cause.change)
        val after = checkNotNull(next())
        assertEquals(world.doseKey("2026-12-23T20:00"), after.key)
        assertFalse(after.isDue)
    }

    @Test
    fun `asked for later it is still the one that is due`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        val reminders = world.process()
        reminders.rearm(Cause.alarm)
        reminders.snooze(checkNotNull(reminders.rung(world.doseKey("2026-12-23T08:00"))))
        val dose = checkNotNull(next())
        assertTrue(dose.isDue)
        assertEquals("the time of the plan, not that of the ring", world.at("2026-12-23T08:00"), dose.at)
    }

    /** What the card of the medication shows. */
    private fun named(slot: String) = world.load(world.process(), world.medication { it.copy(nextDueAt = world.at(slot), nextDueOverdue = world.at(slot) < HLClock.now()) })

    @Test
    fun `a dose the server has moved on from gives way to the one it names`() {
        named("2026-12-23T08:00")
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.now("2026-12-23T09:30")
        assertEquals(world.doseKey("2026-12-23T08:00"), next()?.key)
        named("2026-12-23T20:00")
        val dose = checkNotNull(next())
        assertEquals(world.doseKey("2026-12-23T20:00"), dose.key)
        assertFalse(dose.isDue)
    }

    @Test
    fun `an overdue dose this phone never rang for is due, and its button knows it`() {
        world.now("2026-12-23T11:00")
        named("2026-12-23T08:00")
        val dose = checkNotNull(next())
        assertEquals(world.doseKey("2026-12-23T08:00"), dose.key)
        assertTrue(dose.isDue)
        assertEquals(world.at("2026-12-23T08:00"), world.process().rung(dose.key)?.slot)
        world.now("2026-12-23T20:00")
        world.process().rearm(Cause.alarm)
        assertEquals("without the server since: the evening has rung, the morning may be missed", world.doseKey("2026-12-23T20:00"), next()?.key)
    }

    @Test
    fun `it says how old the word of the server is once the hourly reading fails`() {
        world.load(world.process(), world.medication())
        val read = HLClock.now()
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertNull(checkNotNull(next()).asOf)
        world.now("2026-12-23T12:00")
        assertEquals(read, checkNotNull(next()).asOf)
    }

    @Test
    fun `it names nothing when the names are hidden, or before the phone was unlocked`() {
        world.load(world.process(), world.medication())
        LockScreenPrivacy.setHideMedicationName(true, UserDefaults.standard)
        val dose = checkNotNull(next())
        assertFalse(dose.name.contains("Secretin"))
        assertEquals("", dose.dose)
        world.isUnlocked = false
        assertNull(next())
    }
}

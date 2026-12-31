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

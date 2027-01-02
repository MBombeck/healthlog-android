package dev.healthlog.android.services

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import dev.healthlog.android.cache.DoseReminderStore
import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.cache.ReminderLog.Outcome
import dev.healthlog.android.cache.ReminderLog.Way
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.DoseSnooze
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.NamedDoses
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeContent
import dev.healthlog.android.stores.LowStockRunwayPrefStore
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** What rings, what stands in the shade and what is written down, on the oldest and the newest Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = ReminderTestApplication::class)
class DoseRemindersTest {
    @get:Rule
    val world = ReminderTestWorld()

    private val twoDays = listOf("2026-12-23T08:00", "2026-12-23T20:00", "2026-12-24T08:00", "2026-12-24T20:00")

    @Test
    fun `every dose of two days stands, on time and also while the phone sleeps`() {
        world.load(world.process(), world.medication())
        assertEquals(twoDays, world.set)
        assertTrue(world.alarms.scheduledAlarms.all { it.isAllowWhileIdle() && it.getType() == AlarmManager.RTC_WAKEUP })
        assertEquals(listOf(true), world.refreshes)
    }

    @Test
    fun `two medications at the same time are one alarm and two notifications`() {
        val reminders = world.process()
        world.load(reminders, world.medication("a"), world.medication("b"))
        assertEquals(twoDays, world.set)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals(2, world.shown.size)
    }

    @Test
    fun `a critical dose is an alarm clock and rings until somebody answers`() {
        world.load(world.process(), world.medication(times = intArrayOf(8)) { it.copy(criticalAlarmEnabled = true) })
        assertTrue(world.alarms.scheduledAlarms.all { it.getAlarmClockInfo() != null })
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        val shown = world.shown.single()
        assertEquals(NotificationChannels.criticalDose.id, shown.channelId)
        assertTrue(shown.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals(Notification.CATEGORY_ALARM, shown.category)
        assertEquals(Way.alarmClock, world.log.read().single().way)
    }

    @Test
    fun `without the right the phone rings when it sees fit, and with it on time again`() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        world.load(world.process(), world.medication())
        // Taking the right away deletes the alarms and ends the process, and says nothing.
        world.loseAlarms()
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertEquals(emptyList<String>(), world.set)
        world.process().rearm(Cause.refresh)
        assertEquals("the hourly refresh heals it", twoDays, world.set)
        world.now("2026-12-23T08:20")
        world.process().rearm(Cause.alarm)
        assertEquals(Way.inexact, world.log.read().single().way)
        assertEquals(1200.0, world.log.read().single().deviation, 0.0)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        world.process().rearm(Cause.access)
        world.now("2026-12-23T20:00")
        world.process().rearm(Cause.alarm)
        assertEquals(Way.exact, world.log.read().last().way)
    }

    @Test
    fun `a restart and an update leave the same alarms`() {
        world.load(world.process(), world.medication())
        for (cause in listOf(Cause.boot, Cause.update)) {
            world.loseAlarms()
            world.process().rearm(cause)
            assertEquals("$cause", twoDays, world.set)
        }
    }

    /** 02:30 comes twice that night. An older version of the app set the alarm on the second one. */
    @Test
    fun `an alarm that stands on the second of two times goes when the phone plans again`() {
        world.now("2027-10-30T20:00")
        val medication = world.medication { it.copy(schedule = world.daily(TimeOfDay(2, 30))) }
        world.load(world.process(), medication)
        val first = Instant.parse("2027-10-31T00:30:00Z")
        val second = first.plusSeconds(3600)
        val store = DoseReminderStore(world.closed.resolve(DoseReminderStore.filename))
        val stands = store.read()
        val old = stands.armed.first().copy(
            alarm = stands.armed.first().alarm.copy(occurrence = second, ringsAt = second, closesAt = second.plusSeconds(7200)), id = "older",
        )
        store.write(stands.copy(armed = listOf(old) + stands.armed.drop(1)))
        world.loseAlarms()
        DoseAlarmScheduler(world.context).set("older", second, isCritical = false)

        world.process().rearm(Cause.update)
        fun moments() = world.alarms.scheduledAlarms.map { Instant.ofEpochMilli(it.getTriggerAtMs()) }.sorted()
        assertEquals(listOf(first, Instant.parse("2027-11-01T01:30:00Z")), moments())
        HLClock.hold(first, ZoneId.of("Europe/Berlin"))
        world.process().rearm(Cause.alarm)
        assertEquals(1, world.shown.size)
        assertFalse("the second one", second in moments())
        HLClock.hold(second, ZoneId.of("Europe/Berlin"))
        world.process().rearm(Cause.refresh)
        assertEquals("rang once", listOf(Outcome.shown), world.outcomes)
    }

    @Test
    fun `a medication entered beside a list nobody could read joins the plan`() {
        world.load(world.process(), world.medication())
        fun tell(isWholeList: Boolean, vararg medications: Medication) = runBlocking {
            world.process().update(ReminderSnapshot("user-1", ZoneId.of("Europe/Berlin"), medications.toList(), null, null, isWholeList = isWholeList))
        }
        tell(isWholeList = false, world.medication("med-2", 12))
        assertEquals((twoDays + listOf("2026-12-23T12:00", "2026-12-24T12:00")).sorted(), world.set)
        tell(isWholeList = false, world.medication("med-2", 13))
        assertEquals("changed, not twice", (twoDays + listOf("2026-12-23T13:00", "2026-12-24T13:00")).sorted(), world.set)
        tell(isWholeList = true, world.medication("med-2", 13))
        assertEquals("a list that was read is the whole truth", listOf("2026-12-23T13:00", "2026-12-24T13:00"), world.set)
    }

    @Test
    fun `the day of a rule the app cannot read holds until the server names another`() {
        val times = world.daily(TimeOfDay(8, 0), TimeOfDay(20, 0))
        fun unread(next: String?) = world.medication {
            it.copy(nextDueAt = next?.let(world::at), schedule = MedicationSchedule(entries = times.entries.map { entry -> entry.copy(unreadRule = "FREQ=DAILY;INTERVAL=3") }))
        }
        world.load(world.process(), unread("2026-12-23T08:00"))
        assertEquals(twoDays.take(2), world.set)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.load(world.process(), unread(null))
        assertEquals("the evening rings without a word of the server", listOf("2026-12-23T20:00"), world.set)
        world.now("2026-12-23T20:00")
        world.process().rearm(Cause.alarm)
        assertEquals("nothing on the days between", emptyList<String>(), world.set)
        world.load(world.process(), unread("2026-12-26T08:00"))
        assertEquals(listOf("2026-12-26T08:00", "2026-12-26T20:00"), world.set)
    }

    private fun damage(vararg files: File) = files.forEach { it.writeText("""{"ownerID":"user-1","medic""") }

    private val states: List<File>
        get() = world.closed.listFiles().orEmpty().filter { it.name.startsWith(DoseReminderStore.filename) }

    @Test
    fun `a file that broke off while it was written costs no alarm`() {
        world.load(world.process(), world.medication())
        damage(world.closed.resolve(DoseReminderStore.filename))
        world.process().rearm(Cause.refresh)
        assertEquals(twoDays, world.set)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals("with its name, from the last good one", listOf("Secretin"), world.titles)
    }

    @Test
    fun `when nothing can be read any more the alarms stand, and the person is told`() {
        world.load(world.process(), world.medication())
        damage(*states.toTypedArray())
        world.process().rearm(Cause.refresh)
        assertEquals("no alarm goes", twoDays, world.set)
        val notice = "android.reminders.unreadable.title"
        assertEquals(listOf(notice), world.titles)
        world.loseAlarms()
        world.process().rearm(Cause.boot)
        assertEquals("nor with a restart", twoDays, world.set)
        world.now("2026-12-23T08:00")
        // One that rang is no longer set.
        world.loseAlarms()
        world.process().rearm(Cause.alarm)
        assertEquals("it rings without a name", setOf(notice, "android.reminders.locked.title"), world.titles.toSet())
        assertEquals(twoDays.drop(1), world.set)
        world.load(world.process(), world.medication())
        assertEquals("the next list heals it", twoDays.drop(1) + "2026-12-25T08:00", world.set)
        assertEquals("and the open dose stands there with its name", listOf("Secretin"), world.titles)
    }

    @Test
    fun `the last good file leaves with the account`() {
        world.load(world.process(), world.medication())
        world.process().rearm(Cause.refresh)
        runBlocking { world.process().clear() }
        assertEquals(emptyList<File>(), states)
        world.process().rearm(Cause.launch)
        assertEquals(emptyList<String>(), world.set)
        assertEquals(emptyList<String>(), world.titles)
    }

    @Test
    fun `a dose rings with the amount of its own plan`() {
        fun plan(hour: Int, dose: String) = world.daily(TimeOfDay(hour, 0)).entries.single().copy(dose = dose)
        world.load(world.process(), world.medication { it.copy(schedule = MedicationSchedule(entries = listOf(plan(8, "5 mg"), plan(20, "20 mg")))) })
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals("5 mg", world.shown.single().extras.getString(Notification.EXTRA_TEXT))
        world.now("2026-12-23T20:00")
        world.process().rearm(Cause.alarm)
        assertTrue(world.shown.any { it.extras.getString(Notification.EXTRA_TEXT) == "20 mg" })
    }

    @Test
    fun `a dose rings once, with name, dose and three buttons`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        val shown = world.shown.single()
        assertEquals("Secretin", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("10 mg", shown.extras.getString(Notification.EXTRA_TEXT))
        // The short "Later" of the alarm: the three share the width of the notification, and a longer one is cut off.
        assertEquals(listOf("med.dose.action.take", "alarm.action.snooze", "med.dose.action.skip"), shown.actions.map { it.title.toString() })
        assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
        assertEquals("nothing of it on a phone that hides what is private", "Medication reminder", shown.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertNotNull(shown.contentIntent)
        // Whatever comes next does not ring for it again.
        for (cause in Cause.entries) world.process().rearm(cause)
        assertEquals(listOf(Outcome.shown), world.outcomes)
        assertEquals("the plan goes on", "2026-12-25T08:00", world.set.last())
    }

    /** The tests have no texts, so a text is the key it stands under. */
    @Test
    fun `a counted dose stands in the notification in the language of the phone, not as the server stores it`() {
        world.load(world.process(), world.medication("a") { it.copy(dose = "2 tablets") }, world.medication("b") { it.copy(dose = "2 tablets", criticalAlarmEnabled = true) })
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        val texts = world.shown.map { "${it.extras.getString(Notification.EXTRA_TITLE)} ${it.extras.getString(Notification.EXTRA_TEXT)}" }
        assertEquals(2, texts.count { "2\u00A0medications.dose.unit.tablets.other" in it })
        assertTrue("$texts", texts.none { "2 tablets" in it })
    }

    @Test
    fun `a clock that is set back rings for no dose twice, one set forward for none too few`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.now("2026-12-23T07:30")
        world.process().rearm(Cause.clock)
        assertFalse("2026-12-23T08:00" in world.set)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals(1, world.log.read().size)
        // Over the evening dose, by a quarter of an hour.
        world.now("2026-12-23T20:15")
        world.process().rearm(Cause.clock)
        assertEquals(2, world.shown.size)
        assertEquals(listOf(Outcome.shown, Outcome.shown), world.outcomes)
    }

    @Test
    fun `a clock that was a day ahead costs no dose once it is right again`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-24T08:00")
        world.process().rearm(Cause.clock)
        world.now("2026-12-23T07:00")
        world.process().rearm(Cause.clock)
        assertEquals(twoDays, world.set)
        assertEquals("what rang on the wrong clock is forgotten, and its buttons would do nothing", 0, world.shown.size)
    }

    @Test
    fun `a restart and an update empty the shade, and what nobody answered stands there again`() {
        world.load(world.process(), world.medication("a"), world.medication("b") { it.copy(criticalAlarmEnabled = true) }, world.medication("c"))
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.swipeAway(world.doseKey("2026-12-23T08:00", "c"))
        world.process().rearm(Cause.refresh)
        val empty = listOf<Pair<Cause, () -> Unit>>(Cause.boot to world::restart, Cause.update to world::updateApp, Cause.launch to world::restart)
        for ((index, cause) in empty.withIndex()) {
            cause.second()
            assertEquals(0, world.shown.size)
            world.now("2026-12-23T08:1$index")
            world.process().rearm(cause.first)
            assertEquals("${cause.first}: not the one somebody wiped away", setOf("a", "b"), world.tags.map { it.substringBefore("@") }.toSet())
            for (shown in world.shown) {
                val isCritical = shown.channelId == NotificationChannels.criticalDose.id
                assertEquals("a critical one goes on ringing", isCritical, shown.flags and Notification.FLAG_INSISTENT != 0)
                assertEquals("the other made its noise", !isCritical, shown.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY)
            }
        }
        world.restart()
        world.now("2026-12-23T19:00")
        world.process().rearm(Cause.boot)
        assertEquals("the iPhone still has it as well", 2, world.shown.size)
        assertTrue("its time is over, it only stands", world.shown.none { it.flags and Notification.FLAG_INSISTENT != 0 })
        assertEquals("each rang once", 3, world.log.read().size)
        // Answered elsewhere while the phone was off.
        world.restart()
        world.load(world.process(), world.medication("a"), resolved = listOf(ResolvedSlot("a", world.at("2026-12-23T08:00"))))
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `a reminder that still stands is never forgotten, one that is gone is after two days`() {
        val weekly = Cadence.Weekdays(setOf(Weekday.wed))
        val medication = world.medication { it.copy(schedule = MedicationSchedule(entries = it.schedule.entries.map { entry -> entry.copy(cadence = weekly, timesOfDay = listOf(TimeOfDay(8, 0))) })) }
        world.load(world.process(), medication)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        val doseKey = world.doseKey("2026-12-23T08:00")
        world.now("2026-12-25T17:00")
        world.process().rearm(Cause.refresh)
        assertEquals(1, world.shown.size)
        assertNotNull("its buttons work", world.process().rung(doseKey))
        assertEquals(listOf(doseKey), runBlocking { world.process().openDoses() }.map { it.doseKey }.filter { it == doseKey })
        world.load(world.process(), medication, resolved = listOf(ResolvedSlot("med-1", world.at("2026-12-23T08:00"))))
        assertEquals("and it goes when the dose was recorded elsewhere", 0, world.shown.size)
        world.process().rearm(Cause.refresh)
        assertNull(world.process().rung(doseKey))
    }

    @Test
    fun `last night's dose is asked for after midnight and goes with the answer of the window`() {
        val medication = world.medication(times = intArrayOf(22))
        world.load(world.process(), medication)
        world.now("2026-12-23T22:00")
        world.process().rearm(Cause.alarm)
        world.now("2026-12-24T00:20")
        // The list of the new day knows nothing of it.
        world.load(world.process(), medication)
        assertEquals(1, world.shown.size)
        assertTrue(world.doseKey("2026-12-23T22:00") in runBlocking { world.process().openDoses() }.map { it.doseKey })
        val beyond = listOf(ResolvedSlot("med-1", world.at("2026-12-23T22:00")))
        runBlocking { world.process().update(ReminderSnapshot("user-1", ZoneId.of("Europe/Berlin"), listOf(medication), emptyList(), HLClock.now(), resolvedBeyondToday = beyond)) }
        assertEquals(0, world.shown.size)
        assertFalse(world.doseKey("2026-12-23T22:00") in runBlocking { world.process().openDoses() }.map { it.doseKey })
    }

    @Test
    fun `another zone moves the alarms, the dose stays at eight on the clock`() {
        world.load(world.process(), world.medication(times = intArrayOf(8)))
        val newYork = ZoneId.of("America/New_York")
        HLClock.hold(world.at("2026-12-23T07:00"), newYork)
        world.process().rearm(Cause.timeZone)
        assertEquals("eight in New York is fourteen in Berlin", listOf("2026-12-23T14:00", "2026-12-24T14:00"), world.set)
    }

    @Test
    fun `both nights on which the clocks change`() {
        for ((before, expected) in listOf(
            "2026-03-28T21:00" to listOf("2026-03-29T03:30", "2026-03-30T02:30"), "2026-10-24T21:00" to listOf("2026-10-25T02:30", "2026-10-26T02:30"),
        )) {
            world.now(before)
            world.load(world.process(), world.medication { it.copy(schedule = world.daily(TimeOfDay(2, 30))) })
            assertEquals(expected, world.set)
        }
    }

    @Test
    fun `a phone that was off rings late, and for a dose that is over not at all`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T09:30")
        world.process().rearm(Cause.boot)
        assertEquals("the dose is open for two hours", listOf("Secretin"), world.titles)
        world.now("2026-12-24T07:00")
        world.process().rearm(Cause.boot)
        assertEquals(listOf(Outcome.shown, Outcome.missed), world.outcomes)
        assertEquals(1, world.shown.size)
    }

    /** A weekly dose stays open for days. The phone comes back on the third, and only the server knows whether somebody took it. */
    @Test
    fun `a dose the phone was off for rings once, as soon as the server still names it`() {
        val slot = world.at("2026-12-23T08:00")
        val weekly = world.medication(times = intArrayOf(8)) { medication ->
            val entry = medication.schedule.entries.single().copy(cadence = Cadence.Legacy(setOf(Weekday.wed), 1))
            medication.copy(schedule = MedicationSchedule(listOf(entry)), nextDueAt = slot)
        }
        world.load(world.process(), weekly)
        world.now("2026-12-25T10:00")
        world.process().rearm(Cause.boot)
        world.process().rearm(Cause.launch)
        assertEquals("the list on hand is from before", emptyList<String>(), world.titles)
        world.now("2026-12-25T10:05")
        repeat(3) { world.load(world.process(), weekly.copy(nextDueOverdue = true)) }
        assertEquals(listOf("Secretin"), world.titles)
        assertEquals(listOf(Outcome.missed, Outcome.shown), world.outcomes)
        world.load(world.process(), weekly.copy(nextDueAt = world.at("2026-12-30T08:00")), resolved = listOf(ResolvedSlot("med-1", slot)))
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `a dose the phone was off for stays silent once the server names another`() {
        world.load(world.process(), world.medication(times = intArrayOf(8)))
        world.now("2026-12-23T12:00")
        world.process().rearm(Cause.boot)
        world.load(world.process(), world.medication(times = intArrayOf(8)) { it.copy(nextDueAt = world.at("2026-12-24T08:00")) })
        assertEquals(emptyList<String>(), world.titles)
    }

    @Test
    fun `of all the doses the phone was off for one rings`() {
        world.load(world.process(), world.medication(times = intArrayOf(8, 9, 10)))
        world.now("2026-12-23T14:00")
        world.process().rearm(Cause.boot)
        assertEquals(List(3) { Outcome.missed }, world.outcomes)
        for (hour in listOf("08", "09", "10")) {
            world.load(world.process(), world.medication(times = intArrayOf(8, 9, 10)) { it.copy(nextDueAt = world.at("2026-12-23T$hour:00")) })
        }
        assertEquals(1, world.outcomes.count { it == Outcome.shown })
    }

    @Test
    fun `a dose recorded elsewhere takes its notification and its alarm along`() {
        val reminders = world.process()
        world.load(reminders, world.medication())
        world.now("2026-12-23T08:00")
        reminders.rearm(Cause.alarm)
        assertEquals(1, world.shown.size)
        world.load(world.process(), world.medication(), resolved = listOf(ResolvedSlot("med-1", world.at("2026-12-23T08:00")), ResolvedSlot("med-1", world.at("2026-12-23T20:00"))))
        assertEquals(emptyList<String>(), world.titles)
        assertFalse("2026-12-23T20:00" in world.set)
        // Undone on the web: it is open again and rings.
        world.load(world.process(), world.medication())
        assertTrue("2026-12-23T20:00" in world.set)
    }

    @Test
    fun `a weekly dose taken early stays silent also for a process that has not asked yet`() {
        val weekly = world.medication { it.copy(schedule = world.daily(TimeOfDay(9, 0))) }
        val beyond = listOf(ResolvedSlot("med-1", world.at("2026-12-24T09:00")))
        runBlocking { world.process().update(ReminderSnapshot("user-1", ZoneId.of("Europe/Berlin"), listOf(weekly), emptyList(), HLClock.now(), resolvedBeyondToday = beyond)) }
        assertEquals(listOf("2026-12-23T09:00"), world.set)
        world.load(world.process(), weekly)
        assertEquals("the window is unknown to it, not empty", listOf("2026-12-23T09:00"), world.set)
        runBlocking { world.process().update(ReminderSnapshot("user-1", ZoneId.of("Europe/Berlin"), listOf(weekly), emptyList(), HLClock.now(), takenBack = beyond)) }
        assertTrue("taken back it rings again, also when only the last process knew it", "2026-12-24T09:00" in world.set)
        world.load(world.process(), weekly)
        assertTrue("and stays open", "2026-12-24T09:00" in world.set)
    }

    @Test
    fun `the doses the server named stand also after a restart, and an empty answer takes none away`() {
        val plan = MedicationSchedule(entries = world.daily(TimeOfDay(8, 0)).entries.map { it.copy(unreadRule = "FREQ=DAILY;INTERVAL=3") })
        val medication = world.medication { it.copy(schedule = plan, nextDueAt = world.at("2026-12-23T08:00")) }
        fun tell(vararg slots: String) = runBlocking {
            val named = listOf(NamedDoses("med-1", plan, slots.map(world::at)))
            world.process().update(ReminderSnapshot("user-1", ZoneId.of("Europe/Berlin"), listOf(medication), emptyList(), HLClock.now(), named = named))
        }
        val both = listOf("2026-12-23T08:00", "2026-12-23T20:00")
        tell(*both.toTypedArray())
        assertEquals(both, world.set)
        tell()
        assertEquals("empty", both, world.set)
        world.load(world.process(), medication)
        assertEquals("not asked", both, world.set)
        world.restart()
        world.process().rearm(Cause.boot)
        assertEquals("from the files alone", both, world.set)
    }

    @Test
    fun `a dose taken here counts before the server has said a word`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T19:00")
        world.ledger.record(ResolvedDose("med-1", slotAt = world.at("2026-12-23T20:00"), takenAt = HLClock.now(), outcome = MedicationIntakeOutcome.taken, origin = ResolvedDose.ownWriteOrigin))
        runBlocking { world.process().replan() }
        assertFalse("2026-12-23T20:00" in world.set)
    }

    private fun later(vararg until: String) = until.map {
        val slot = world.at("2026-12-23T08:00")
        DoseSnooze(DoseAlarm("med-1", occurrence = slot, ringsAt = slot, closesAt = slot, slot = slot), world.at(it))
    }

    private fun hand(reminders: DoseReminders, snoozes: List<DoseSnooze>, resolved: List<ResolvedSlot> = emptyList()) = runBlocking {
        reminders.update(ReminderSnapshot("user-1", ZoneId.of("Europe/Berlin"), listOf(world.medication()), resolved, HLClock.now(), snoozes = snoozes))
    }

    @Test
    fun `later on a page clears the shade and rings again at that time`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.now("2026-12-23T08:05")
        hand(world.process(), later("2026-12-23T08:35"))
        assertEquals("it no longer asks", 0, world.shown.size)
        assertTrue("${world.set}", "2026-12-23T08:35" in world.set)
        // The next answers bring the same row, and nothing about it is new.
        hand(world.process(), later("2026-12-23T08:35"))
        assertEquals(1, world.set.count { it == "2026-12-23T08:35" })
        world.now("2026-12-23T08:35")
        world.process().rearm(Cause.alarm)
        assertEquals(listOf("Secretin"), world.titles)
        hand(world.process(), emptyList())
        assertEquals("it rang, and stands until somebody answers", 1, world.shown.size)
    }

    @Test
    fun `later survives a dose that is taken and taken back`() {
        world.now("2026-12-23T08:05")
        hand(world.process(), later("2026-12-23T08:35"))
        val dose = listOf(ResolvedSlot("med-1", world.at("2026-12-23T08:00")))
        hand(world.process(), emptyList(), resolved = dose)
        assertFalse("taken it is silent", "2026-12-23T08:35" in world.set)
        hand(world.process(), emptyList())
        assertTrue("open again it rings when it was asked to", "2026-12-23T08:35" in world.set)
    }

    @Test
    fun `the later of two words counts, wherever it was said`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        world.now("2026-12-23T08:05")
        val reminders = world.process()
        hand(reminders, later("2026-12-23T08:10"))
        world.now("2026-12-23T08:10")
        reminders.rearm(Cause.alarm)
        reminders.snooze(checkNotNull(reminders.rung(world.doseKey("2026-12-23T08:00"))))
        val set = world.set
        hand(reminders, later("2026-12-23T08:12"))
        assertEquals("the page is behind", set, world.set)
        hand(reminders, later("2026-12-23T09:30"))
        assertTrue("${world.set}", "2026-12-23T09:30" in world.set)
    }

    @Test
    fun `later means later, also after a restart, and by the span of the account`() {
        val reminders = world.process()
        world.load(reminders, world.medication())
        world.now("2026-12-23T08:00")
        reminders.rearm(Cause.alarm)
        world.now("2026-12-23T08:05")
        val alarm = checkNotNull(reminders.rung("med-1@${world.at("2026-12-23T08:00").epochSecond}"))
        reminders.snooze(alarm)
        assertEquals(emptyList<String>(), world.titles)
        assertEquals("2026-12-23T08:35", world.set.first())
        world.loseAlarms()
        world.process().rearm(Cause.boot)
        assertEquals("2026-12-23T08:35", world.set.first())
        world.now("2026-12-23T08:35")
        world.process().rearm(Cause.alarm)
        assertEquals(listOf("Secretin"), world.titles)
        assertTrue(world.log.read().last().isSnoozed)
        assertEquals("a later ring is the same dose", alarm.doseKey, checkNotNull(reminders.rung(alarm.doseKey)).doseKey)
    }

    @Test
    fun `before the first unlock it only says that something is due, and afterwards what`() {
        world.load(world.process(), world.medication { it.copy(criticalAlarmEnabled = true) })
        for (file in checkNotNull(world.open.listFiles())) {
            val text = file.readText()
            assertFalse(file.name, "Secretin" in text || "10 mg" in text || "med-1" in text || "user-1" in text)
        }
        assertEquals("two fields and no third", setOf("at", "id"), LockedReminder.serializer().descriptor.let { type -> (0 until type.elementsCount).map(type::getElementName).toSet() })

        world.isUnlocked = false
        world.loseAlarms()
        world.now("2026-12-23T07:50")
        world.process().rearm(Cause.lockedBoot)
        assertEquals("the same moments", twoDays, world.set)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        val neutral = world.shown.single()
        assertEquals("android.reminders.locked.title", neutral.extras.getString(Notification.EXTRA_TITLE))
        assertNull(neutral.actions)
        world.process().rearm(Cause.alarm)
        assertEquals("once", 1, world.log.read().size)

        world.isUnlocked = true
        world.now("2026-12-23T08:10")
        world.process().rearm(Cause.boot)
        assertEquals("the right one in its place", 3, world.shown.single().actions.size)
        assertEquals("it made its noise already", Notification.GROUP_ALERT_SUMMARY, world.shown.single().groupAlertBehavior)
        assertEquals(listOf(Outcome.shownLocked), world.outcomes)
    }

    @Test
    fun `no name and no dose where the person wants none`() {
        LockScreenPrivacy.setHideMedicationName(true)
        world.load(world.process(), world.medication("a"), world.medication("b") { it.copy(criticalAlarmEnabled = true) })
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals(setOf("Medication reminder", "alarm.med.title"), world.titles.toSet())
        assertFalse(world.shown.any { "Secretin" in it.extras.toString() || "10 mg" in it.extras.toString() })
        NotificationContentPrivacy.set(true)
        world.now("2026-12-23T20:00")
        world.process().rearm(Cause.alarm)
        assertTrue("notif.privacy.neutral.title" in world.titles)
    }

    @Test
    fun `with notifications off nothing appears, and the log says why`() {
        world.load(world.process(), world.medication())
        world.switchNotifications(false)
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals(listOf(Outcome.blocked), world.outcomes)
        assertEquals("the alarms stay for the day they are on again", 4, world.set.size)
    }

    @Test
    fun `one kind of notification switched off is noticed, in the log and on the page`() {
        val normal = world.medication("a", times = intArrayOf(8))
        val critical = world.medication("b", times = intArrayOf(8)) { it.copy(criticalAlarmEnabled = true) }
        world.load(world.process(), normal)
        assertNull(world.process().access().obstacle)
        world.switchOff(NotificationChannels.criticalDose)
        assertNull("nobody uses it", world.process().access().obstacle)
        val reminders = world.process()
        reminders.access()
        world.load(reminders, normal, critical)
        assertEquals(ReminderAccess.Obstacle.dosesOff, reminders.access().obstacle)
        assertFalse(reminders.access().delivers)
        fun page() = reminders.fix(ReminderAccess.Obstacle.dosesOff).getStringExtra(Settings.EXTRA_CHANNEL_ID)
        assertEquals(NotificationChannels.criticalDose.id, page())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals(mapOf(false to Outcome.shown, true to Outcome.blocked), world.log.read().associate { it.isCritical to it.outcome })
        world.switchOff(NotificationChannels.dose)
        assertEquals(NotificationChannels.dose.id, page())
        world.now("2026-12-24T08:00")
        world.process().rearm(Cause.alarm)
        assertEquals(listOf(Outcome.blocked, Outcome.blocked), world.outcomes.takeLast(2))
    }

    @Test
    fun `hiding the names takes them out of the shade as well`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        LockScreenPrivacy.setHideMedicationName(true)
        runBlocking { world.process().wordingChanged() }
        assertEquals(listOf("Medication reminder"), world.titles)
        world.swipeAway(world.doseKey("2026-12-23T08:00"))
        LockScreenPrivacy.setHideMedicationName(false)
        runBlocking { world.process().wordingChanged() }
        assertEquals("nothing comes back by it", 0, world.shown.size)
    }

    @Test
    fun `the job tries again until it knows that the answer has arrived`() {
        val send = setOf(WorkManagerReminders.send)
        assertEquals(ListenableWorker.Result.success(), refreshOutcome(true, send))
        for (unknown in listOf(false, null)) assertEquals("$unknown", ListenableWorker.Result.retry(), refreshOutcome(unknown, send))
        assertEquals("the hour comes by itself", ListenableWorker.Result.success(), refreshOutcome(null, setOf(WorkManagerReminders.refresh)))
    }

    @Test
    fun `with the account goes everything, and another account finds nothing`() {
        val reminders = world.process()
        world.load(reminders, world.medication())
        world.now("2026-12-23T08:00")
        reminders.rearm(Cause.alarm)
        runBlocking { reminders.clear() }
        assertEquals(emptyList<String>(), world.set)
        assertEquals(0, world.shown.size)
        assertEquals(emptyList<String>(), world.files.map { it.name })
        assertEquals(false, world.refreshes.last())
        world.process().rearm(Cause.boot)
        assertEquals("a restart brings nothing back", emptyList<String>(), world.set)

        world.load(reminders, world.medication("mine"), owner = "user-1")
        world.load(reminders, world.medication("yours", times = intArrayOf(12)), owner = "user-2")
        assertEquals(listOf("2026-12-23T12:00", "2026-12-24T12:00"), world.set)
        runBlocking { reminders.sayThatTheSessionEnded() }
        assertEquals("session.ended.notification.title", world.titles.single())
    }

    @Test
    fun `a supply that runs low is said once, and again after it was filled up`() {
        LowStockRunwayPrefStore.setDays(7)
        fun load(days: Int) = world.load(world.process(), world.medication { it.copy(runwayDays = days) })
        load(20)
        assertEquals(0, world.shown.size)
        load(6)
        assertEquals(NotificationChannels.lowSupply.id, world.shown.single().channelId)
        load(5)
        assertEquals(1, world.shown.size)
        load(40)
        assertEquals("gone with the reason for it", 0, world.shown.size)
        load(6)
        assertEquals(1, world.shown.size)
    }

    @Test
    fun `below the minimum is said once, and the days still after it`() {
        LowStockRunwayPrefStore.setDays(7)
        fun load(isBelow: Boolean, days: Int? = null) = world.load(world.process(), world.medication { it.copy(belowMinimumStock = isBelow, runwayDays = days) })
        load(false)
        assertEquals(0, world.shown.size)
        load(true)
        assertEquals(NotificationChannels.lowSupply.id, world.shown.single().channelId)
        world.swipeAway("low-supply-local.med-1")
        load(true)
        assertEquals("not again while it drains", 0, world.shown.size)
        load(true, days = 5)
        assertEquals("the days say more", 1, world.shown.size)
        world.swipeAway("low-supply-local.med-1")
        load(true, days = 30)
        assertEquals(0, world.shown.size)
        load(false, days = 60)
        load(true, days = 30)
        assertEquals("filled up in between", 1, world.shown.size)
        load(false, days = 60)
        LowStockRunwayPrefStore.setDays(null)
        load(true, days = 30)
        assertEquals("the account switched the alert off", 0, world.shown.size)
    }

    @Test
    fun `a reading out of its range is a quiet note that leads to the laboratory`() {
        val content = ThresholdNudgeContent("Out of range", "Glucose 250", "healthlog://labs")
        assertTrue(world.process().sayOutOfRange(content, "bm-1#above"))
        assertTrue("in the place of the first", world.process().sayOutOfRange(content, "bm-1#above"))
        val shown = world.shown.single()
        assertEquals("Out of range", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(shown.channelId)
        assertEquals("never a sound", NotificationManager.IMPORTANCE_LOW, channel.importance)
        val tap = shadowOf(shown.contentIntent).savedIntent
        assertNull(DoseNotification.landing(tap))
        assertTrue(DoseNotification.leadsToLabs(tap))
        assertFalse("read once", DoseNotification.leadsToLabs(tap))

        NotificationContentPrivacy.set(true)
        world.process().sayOutOfRange(content, "bm-1#above")
        assertFalse("250" in world.shown.single().extras.toString())
        runBlocking { world.process().clear() }
        assertEquals("gone with the account", 0, world.shown.size)
        world.switchOff(NotificationChannels.outOfRange)
        assertFalse(world.process().sayOutOfRange(content, "bm-1#above"))
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `the log can be passed on as it is`() {
        world.load(world.process(), world.medication())
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
        val text = runBlocking { world.process().logText() }
        assertTrue(text, "2026-12-23T07:00:00Z | 2026-12-23T07:00:00Z | 0 s | exact | alarm | shown" in text)
        assertTrue(text, "on time true" in text)
        assertFalse(text, "Secretin" in text || "med-1" in text || "user-1" in text)
    }

    /** Skipped, then taken after all without a connection: the list still names the day counted from the skip. */
    @Test
    fun `a take that waits moves the alarm of a plan counted from the last dose`() {
        for (days in listOf(7, 14)) {
            world.now("2026-12-23T07:00")
            val named = world.at("2026-12-26T08:00")
            val rolling = world.medication("med-$days", 8) {
                it.copy(
                    schedule = MedicationSchedule(listOf(ScheduleEntry(cadence = Cadence.Rolling(days), timesOfDay = listOf(TimeOfDay(8, 0)), windowStart = TimeOfDay(8, 0)))),
                    lastTakenAt = world.at("2026-12-12T08:00"), nextDueAt = named,
                )
            }
            val reminders = world.process()
            world.load(reminders, rolling)
            assertEquals(named, runBlocking { reminders.next() })
            world.now("2026-12-23T21:39")
            world.ledger.record(
                ResolvedDose(rolling.id, slotAt = HLClock.now(), takenAt = HLClock.now(), extra = true, origin = ResolvedDose.ownWriteOrigin, writeKey = "k$days", awaitsUpload = true),
            )
            val expected = world.at("2026-12-23T08:00").atZone(ZoneId.of("Europe/Berlin")).plusDays(days.toLong()).toInstant()
            runBlocking { reminders.replan() }
            assertEquals(expected, runBlocking { reminders.next() })
            // The process ends, and two days later something else is noted.
            world.now("2026-12-25T21:39")
            world.ledger.record(ResolvedDose("other", slotAt = HLClock.now(), takenAt = HLClock.now()))
            world.restart()
            world.process().rearm(Cause.change)
            assertEquals(expected, runBlocking { world.process().next() })
            world.ledger.settleOwnWrite("k$days", landed = false)
            world.process().rearm(Cause.change)
            assertEquals("taken back", named, runBlocking { world.process().next() })
        }
    }

    /** Put off in the notification, then entered in the form without a connection: on its slot, or beside it on a plan counted from the last dose. */
    @Test
    fun `a dose that waits is not rung for again, also when it was put off`() {
        for (isRolling in listOf(false, true)) {
            world.now("2026-12-23T07:00")
            val due = world.at("2026-12-23T08:00")
            val cadence = if (isRolling) Cadence.Rolling(7) else Cadence.Daily
            val dose = world.medication("med-$isRolling", 8) {
                it.copy(schedule = MedicationSchedule(listOf(ScheduleEntry(cadence = cadence, timesOfDay = listOf(TimeOfDay(8, 0)), windowStart = TimeOfDay(8, 0)))), nextDueAt = due)
            }
            val reminders = world.process()
            world.load(reminders, dose)
            world.now("2026-12-23T08:00")
            reminders.rearm(Cause.alarm)
            reminders.snooze(checkNotNull(reminders.rung("${dose.id}@${due.epochSecond}")))
            val again = runBlocking { reminders.next() }
            assertTrue("$isRolling: put off", checkNotNull(again) < world.at("2026-12-23T12:00"))

            world.now("2026-12-23T08:05")
            val slot = if (isRolling) HLClock.now() else due
            world.ledger.record(
                ResolvedDose(dose.id, slotAt = slot, takenAt = HLClock.now(), extra = isRolling.takeIf { it }, origin = ResolvedDose.ownWriteOrigin, writeKey = "k$isRolling", awaitsUpload = true),
            )
            runBlocking { reminders.replan() }
            assertTrue("$isRolling: today is done", checkNotNull(runBlocking { reminders.next() }) > world.at("2026-12-24T00:00"))
            world.restart()
            world.process().rearm(Cause.launch)
            assertTrue("$isRolling: after a restart", checkNotNull(runBlocking { world.process().next() }) > world.at("2026-12-24T00:00"))
            assertEquals(0, world.shown.size)
        }
    }

    /** The server files such a take under its own time, so no resolved slot says that the dose is done. The date it names does. */
    @Test
    fun `a dose of a plan counted from the last one goes with an answer from elsewhere`() {
        world.now("2026-12-23T07:00")
        val rolling = world.medication("med-7", 8) {
            it.copy(
                schedule = MedicationSchedule(listOf(ScheduleEntry(cadence = Cadence.Rolling(7), timesOfDay = listOf(TimeOfDay(8, 0)), windowStart = TimeOfDay(8, 0)))),
                lastTakenAt = world.at("2026-12-16T08:00"), nextDueAt = world.at("2026-12-23T08:00"),
            )
        }
        val reminders = world.process()
        world.load(reminders, rolling)
        world.now("2026-12-23T08:00")
        reminders.rearm(Cause.alarm)
        assertEquals(1, world.shown.size)
        world.now("2026-12-23T09:00")
        world.load(reminders, rolling)
        assertEquals("still open", 1, world.shown.size)
        world.load(reminders, rolling.copy(lastTakenAt = world.at("2026-12-23T08:50"), nextDueAt = world.at("2026-12-30T08:00")))
        assertEquals(0, world.shown.size)
        assertEquals(world.at("2026-12-30T08:00"), runBlocking { reminders.next() })
    }
}

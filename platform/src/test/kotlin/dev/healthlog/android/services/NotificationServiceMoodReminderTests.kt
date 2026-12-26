package dev.healthlog.android.services

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.stores.MoodReminder
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The question about the mood: every evening at the hour of the account, by the clock of the phone, and never when it was answered already. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = ReminderTestApplication::class)
class NotificationServiceMoodReminderTests {
    @get:Rule
    val world = ReminderTestWorld()

    private fun wanted(hour: Int = 20, lastEntryAt: Instant? = Instant.EPOCH, owner: String = "user-1") =
        runBlocking { world.process().updateMood(owner, MoodReminder(hour, lastEntryAt)) }

    private fun ring(at: String) {
        world.now(at)
        world.process().rearm(Cause.alarm)
    }

    @Test
    fun `it rings every evening at its hour, once`() {
        wanted()
        assertEquals(listOf("2026-12-23T20:00"), world.set)
        assertEquals("the hourly look heals a lost alarm", listOf(true), world.refreshes)
        ring("2026-12-23T20:00")
        val shown = world.shown.single()
        assertEquals("How are you feeling?", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Take a moment to log your mood for today.", shown.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Log mood", "Snooze 1 h", "Skip today"), shown.actions.map { it.title.toString() })
        val channel = checkNotNull(world.context.getSystemService(NotificationManager::class.java).getNotificationChannel(shown.channelId))
        assertEquals("not as urgent as a dose", NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        world.process().withdrawMood()
        // The clock was a little ahead and is set right.
        for (at in listOf("2026-12-23T20:00", "2026-12-23T19:59", "2026-12-23T20:30")) ring(at)
        assertEquals(emptyList<String>(), world.titles)
        assertEquals(listOf("2026-12-24T20:00"), world.set)
    }

    @Test
    fun `whoever has said how they feel today is not asked`() {
        wanted()
        wanted(lastEntryAt = world.at("2026-12-23T19:30"))
        ring("2026-12-23T20:00")
        assertEquals(emptyList<String>(), world.titles)
        ring("2026-12-24T20:00")
        assertEquals("the next day is another one", 1, world.shown.size)
        wanted(lastEntryAt = world.at("2026-12-24T20:01"))
        assertEquals("answered in the app, so the question goes", emptyList<String>(), world.titles)
        // A start in the background has read no entries, and that is no "none".
        world.now("2026-12-25T19:00")
        wanted(lastEntryAt = world.at("2026-12-25T18:00"))
        wanted(lastEntryAt = null)
        ring("2026-12-25T20:00")
        assertEquals(emptyList<String>(), world.titles)
    }

    @Test
    fun `later is an hour later, and not today is tomorrow`() {
        wanted()
        ring("2026-12-23T20:00")
        world.process().snoozeMood()
        assertEquals(emptyList<String>(), world.titles)
        assertEquals(listOf("2026-12-23T21:00"), world.set)
        ring("2026-12-23T21:00")
        assertEquals(listOf("How are you feeling right now?"), world.titles)
        world.process().withdrawMood()
        assertEquals(emptyList<String>(), world.titles)
        assertEquals(listOf("2026-12-24T20:00"), world.set)
    }

    @Test
    fun `another hour, a restart and an update set it anew, and off takes it away`() {
        wanted()
        wanted(hour = 21)
        assertEquals(listOf("2026-12-23T21:00"), world.set)
        for (cause in listOf(Cause.boot, Cause.update)) {
            world.loseAlarms()
            world.process().rearm(cause)
            assertEquals("$cause", listOf("2026-12-23T21:00"), world.set)
        }
        ring("2026-12-23T21:00")
        runBlocking { world.process().updateMood("user-1", null) }
        assertEquals(emptyList<String>(), world.set + world.titles)
        assertEquals(false, world.refreshes.last())
        world.process().rearm(Cause.refresh)
        assertEquals(emptyList<String>(), world.set)
    }

    @Test
    fun `it goes by the clock on the wall, on a journey and when the summer time ends`() {
        wanted()
        HLClock.hold(world.at("2026-12-23T12:00"), ZoneId.of("America/New_York"))
        world.process().rearm(Cause.timeZone)
        assertEquals("eight in the evening over there", listOf("2026-12-24T02:00"), world.set)
        world.now("2027-10-30T21:00")
        world.process().rearm(Cause.refresh)
        assertEquals(listOf("2027-10-31T20:00"), world.set)
    }

    @Test
    fun `hours too late nobody is asked about a day that is over`() {
        wanted()
        world.now("2026-12-24T07:00")
        world.process().rearm(Cause.boot)
        assertEquals(emptyList<String>(), world.titles)
        assertEquals(listOf("2026-12-24T20:00"), world.set)
    }

    @Test
    fun `a dose of the same minute rings for both, so that neither waits for the other`() {
        world.load(world.process(), world.medication(times = intArrayOf(20)))
        wanted()
        assertEquals(listOf("2026-12-23T20:00", "2026-12-24T20:00"), world.set)
        assertEquals(1, world.alarms.scheduledAlarms.count { it.getTriggerAtMs() == world.at("2026-12-23T20:00").toEpochMilli() && it.getType() == AlarmManager.RTC_WAKEUP })
        ring("2026-12-23T20:00")
        assertEquals(setOf("Secretin", "How are you feeling?"), world.titles.toSet())
        // The dose goes, the question stays.
        world.load(world.process())
        assertEquals(listOf("2026-12-24T20:00"), world.set)
    }

    @Test
    fun `another account and a sign-out leave nothing of it`() {
        wanted()
        ring("2026-12-23T20:00")
        world.load(world.process(), owner = "user-2")
        assertEquals(emptyList<String>(), world.set + world.titles)
        wanted(owner = "user-2")
        assertEquals(1, world.set.size)
        world.load(world.process(), world.medication(times = intArrayOf(8)), owner = "user-2")
        assertTrue("the plan of the doses leaves the question alone", "2026-12-24T20:00" in world.set)
        runBlocking { world.process().clear() }
        assertEquals(emptyList<String>(), world.set)
    }

    @Test
    fun `switched off in the system nothing appears, and hidden words name nothing`() {
        wanted()
        world.switchOff(NotificationChannels.mood)
        ring("2026-12-23T20:00")
        assertEquals(emptyList<String>(), world.titles)
        assertEquals(listOf("2026-12-24T20:00"), world.set)
    }

    @Test
    fun `while content is hidden the question does not name the mood`() {
        wanted()
        NotificationContentPrivacy.set(true)
        ring("2026-12-23T20:00")
        assertFalse(world.titles.single() == "How are you feeling?")
        NotificationContentPrivacy.set(false)
        runBlocking { world.process().wordingChanged() }
        assertEquals("said anew, in the words the person chose", listOf("How are you feeling?"), world.titles)
    }

    @Test
    fun `a tap opens the form once, and is no dose`() {
        wanted()
        ring("2026-12-23T20:00")
        val shown = world.shown.single()
        for (tap in listOf(shown.contentIntent, shown.actions.first().actionIntent)) {
            // The system hands every tap a copy.
            val intent = Intent(shadowOf(tap).savedIntent)
            assertEquals(null, DoseNotification.landing(intent))
            assertTrue(DoseNotification.asksForMood(intent))
            assertFalse("turning the phone does not open it again", DoseNotification.asksForMood(intent))
        }
    }
}

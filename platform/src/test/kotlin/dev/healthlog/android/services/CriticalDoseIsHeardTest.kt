package dev.healthlog.android.services

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Vibrator
import android.provider.Settings
import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.cache.ReminderLog.Outcome
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The system shows a critical dose and makes no sound. It does not say so, so the phone listens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = ReminderTestApplication::class)
class CriticalDoseIsHeardTest {
    @get:Rule
    val world = ReminderTestWorld()

    private val slot = ResolvedSlot("med-1", world.at("2026-12-23T08:00"))

    /** Only what stands for today: the dose of tomorrow is always there as well. */
    private val tries: List<String>
        get() = world.set.filter { it.startsWith("2026-12-23") }

    private fun critical(isCritical: Boolean = true) = world.medication(times = intArrayOf(8)) { it.copy(criticalAlarmEnabled = isCritical) }

    /** One critical dose at eight, and it is eight. */
    private fun ring(isCritical: Boolean = true) {
        world.load(world.process(), critical(isCritical))
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
    }

    private fun listen(asked: suspend () -> Unit = {}) = runBlocking { world.process().makeHeard(asked) }

    /** What the alarm of the next try does. */
    private fun tryAgain(at: String) {
        world.now(at)
        world.process().rearm(Cause.alarm)
        listen()
    }

    private fun assertOver(rings: Int = world.ownRings) {
        assertEquals("no further try", emptyList<String>(), tries)
        for (minute in listOf("08:01", "08:03", "08:07", "08:15")) tryAgain("2026-12-23T$minute")
        assertEquals("nothing rings any more", rings, world.ownRings)
        assertEquals(emptyList<String>(), tries)
    }

    @Test
    fun `a phone that rings is left alone`() {
        ring()
        assertEquals("the next try stands before anybody listens", listOf("2026-12-23T08:01"), tries)
        val shown = world.shown.single()
        listen()
        assertEquals("the same one, not shown anew", shown, world.shown.single())
        assertOver(rings = 0)
    }

    @Test
    fun `silent, the app rings itself, four times more and later each time`() {
        world.systemRings = { false }
        ring()
        val shown = world.shown.single()
        listen()
        val seen = mutableListOf<String>()
        while (tries.isNotEmpty()) {
            seen += tries.single()
            tryAgain(tries.single())
        }
        assertEquals(listOf("08:01", "08:03", "08:07", "08:15").map { "2026-12-23T$it" }, seen)
        assertEquals(5, world.ownRings)
        assertEquals("one notification, and it still stands", shown, world.shown.single())
        assertEquals("one line in the log", listOf(Outcome.shown), world.outcomes)
        tryAgain("2026-12-23T08:31")
        assertEquals(5, world.ownRings)
    }

    @Test
    fun `later and skip end it at once, and the next try with it`() {
        for (answer in listOf<DoseReminders.() -> Unit>({ snooze(checkNotNull(rung(world.doseKey("2026-12-23T08:00")))) }, { withdraw(checkNotNull(rung(world.doseKey("2026-12-23T08:00")))) })) {
            world.now("2026-12-23T07:00")
            world.restart()
            runBlocking { world.process().clear() }
            world.ownRings = 0
            world.systemRings = { false }
            ring()
            world.whileItRings = { world.process().answer() }
            listen()
            assertTrue(world.stoppedByAnswer)
            assertEquals(1, world.ownRings)
            assertEquals(emptyList<String>(), tries.filter { it < "2026-12-23T08:20" })
        }
    }

    @Test
    fun `wiped away it is quiet`() {
        world.systemRings = { false }
        ring()
        world.whileItRings = { world.swipeAway(world.doseKey("2026-12-23T08:00")) }
        listen()
        assertTrue(world.stoppedByAnswer)
        tryAgain("2026-12-23T08:01")
        assertOver(rings = 1)
    }

    @Test
    fun `recorded in the app or on another device it ends, and nothing is shown again`() {
        world.systemRings = { false }
        ring()
        world.whileItRings = { world.load(world.process(), critical(), resolved = listOf(slot)) }
        listen()
        assertTrue(world.stoppedByAnswer)
        assertEquals(0, world.shown.size)
        assertOver(rings = 1)
        assertEquals(0, world.shown.size)
    }

    @Test
    fun `the server is asked before the app rings`() {
        world.systemRings = { false }
        ring()
        listen(asked = { world.load(world.process(), critical(), resolved = listOf(slot)) })
        assertOver(rings = 0)
    }

    @Test
    fun `an answer the server refuses brings the dose back without a sound`() {
        world.systemRings = { false }
        ring()
        val alarm = checkNotNull(world.process().rung(world.doseKey("2026-12-23T08:00")))
        world.process().withdraw(alarm)
        assertTrue(world.process().showAgain(alarm))
        assertOver(rings = 0)
        assertEquals(1, world.shown.size)
    }

    @Test
    fun `what the person wants quiet stays quiet, and the notification stands`() {
        world.systemRings = { false }
        for (wanted in CriticalSilence.entries) {
            world.now("2026-12-23T07:00")
            runBlocking { world.process().clear() }
            world.wantedSilence = wanted
            ring()
            listen()
            assertEquals("$wanted", 1, world.shown.size)
            assertOver(rings = 0)
        }
    }

    @Test
    fun `silenced while the app rings, it ends`() {
        world.systemRings = { false }
        ring()
        world.whileItRings = { world.wantedSilence = CriticalSilence.volumeZero }
        listen()
        assertTrue(world.stoppedByAnswer)
        tryAgain("2026-12-23T08:01")
        assertOver(rings = 1)
    }

    @Test
    fun `without notifications nothing rings`() {
        world.systemRings = { false }
        world.switchNotifications(false)
        ring()
        listen()
        assertEquals(listOf(Outcome.blocked), world.outcomes)
        assertOver(rings = 0)
    }

    @Test
    fun `a dose that is not critical is as before`() {
        world.systemRings = { false }
        ring(isCritical = false)
        assertEquals(0, world.shown.single().flags and Notification.FLAG_INSISTENT)
        listen()
        assertOver(rings = 0)
    }

    @Test
    fun `after a restart it rings anew, and is listened to anew`() {
        ring()
        listen()
        world.systemRings = { false }
        world.now("2026-12-23T08:20")
        world.restart()
        world.process().rearm(Cause.boot)
        listen()
        assertEquals(1, world.ownRings)
        assertEquals(listOf("2026-12-23T08:21"), tries)
    }

    // MARK: - What the phone says

    private val audio by lazy { world.context.getSystemService(AudioManager::class.java) }
    private val notifications by lazy { world.context.getSystemService(NotificationManager::class.java) }

    @Test
    fun `every silence somebody chose is seen, and only those that last stand on the page`() {
        val sound = PhoneAlarmSound(world.context)
        fun obstacle() = ReminderAccessReader(world.context).read(remindsCritically = true).obstacle
        fun way() = ReminderAccessReader(world.context).fix(ReminderAccess.Obstacle.criticalSilent).action
        // Here every volume is zero at first.
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        assertNull(sound.wantedSilence())
        assertNull(obstacle())

        audio.mode = AudioManager.MODE_IN_CALL
        assertEquals(CriticalSilence.call, sound.wantedSilence())
        assertNull("a call ends by itself", obstacle())
        audio.mode = AudioManager.MODE_NORMAL

        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        assertEquals(CriticalSilence.volumeZero, sound.wantedSilence())
        assertEquals(ReminderAccess.Obstacle.criticalSilent, obstacle())
        assertNull("nobody uses it", ReminderAccessReader(world.context).read(remindsCritically = false).obstacle)
        assertEquals(Settings.ACTION_SOUND_SETTINGS, way())
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)

        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        fun disturb(filter: Int, alarms: Boolean): CriticalSilence? {
            notifications.notificationPolicy = NotificationManager.Policy(if (alarms) NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS else 0, 0, 0)
            notifications.setInterruptionFilter(filter)
            return sound.wantedSilence()
        }
        assertEquals(CriticalSilence.doNotDisturb, disturb(NotificationManager.INTERRUPTION_FILTER_NONE, alarms = true))
        assertEquals(CriticalSilence.doNotDisturb, disturb(NotificationManager.INTERRUPTION_FILTER_PRIORITY, alarms = false))
        assertNull(disturb(NotificationManager.INTERRUPTION_FILTER_PRIORITY, alarms = true))
        assertNull(disturb(NotificationManager.INTERRUPTION_FILTER_ALARMS, alarms = false))
        assertNull(disturb(NotificationManager.INTERRUPTION_FILTER_ALL, alarms = false))

        checkNotNull(notifications.getNotificationChannel(NotificationChannels.criticalDose.id)).setSound(null, null)
        assertEquals(CriticalSilence.soundTakenAway, sound.wantedSilence())
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, way())
    }

    @Test
    fun `the phone counts as ringing only with an alarm, not with music`() {
        fun plays(vararg usages: Int) = shadowOf(audio).setActivePlaybackConfigurationsFor(usages.map { AudioAttributes.Builder().setUsage(it).build() })
        val sound = PhoneAlarmSound(world.context)
        assertFalse(sound.isRinging())
        plays(AudioAttributes.USAGE_MEDIA)
        assertFalse(sound.isRinging())
        plays(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_ALARM)
        assertTrue(sound.isRinging())
    }

    @Test
    fun `its own ring shakes the phone until it ends`() = runBlocking {
        val vibrator = shadowOf(world.context.getSystemService(Vibrator::class.java))
        var goesOn = true
        val ring = async(start = CoroutineStart.UNDISPATCHED) { PhoneAlarmSound(world.context).ring { goesOn } }
        assertTrue(vibrator.isVibrating)
        goesOn = false
        ring.await()
        assertFalse(vibrator.isVibrating)
    }
}

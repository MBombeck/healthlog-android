package dev.healthlog.android.services

import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Vibrator
import dev.healthlog.android.cache.ReminderLog.Cause
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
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

/** The system shows a critical dose and makes no sound. It does not say so, so the phone listens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = ReminderTestApplication::class)
class CriticalDoseIsHeardTest {
    @get:Rule
    val world = ReminderTestWorld()

    private val nextTry = "2026-12-23T08:01"

    /** One critical dose at eight, and it is eight. */
    private fun ring(isCritical: Boolean = true) {
        world.load(world.process(), world.medication(times = intArrayOf(8)) { it.copy(criticalAlarmEnabled = isCritical) })
        world.now("2026-12-23T08:00")
        world.process().rearm(Cause.alarm)
    }

    private fun listen() = runBlocking { world.process().makeHeard() }

    @Test
    fun `the next try stands before anybody listens, and goes once the phone rings`() {
        ring()
        assertTrue("${world.set}", nextTry in world.set)
        listen()
        assertEquals(0, world.ownRings)
        assertFalse("${world.set}", nextTry in world.set)
        world.process().rearm(Cause.refresh)
        assertFalse("heard once is heard", nextTry in world.set)
    }

    @Test
    fun `a silent one is played again, and that can be enough`() {
        ring()
        val first = world.shown.single()
        world.systemRings = { world.shown.single() !== first }
        listen()
        assertEquals(0, world.ownRings)
        assertFalse(nextTry in world.set)
    }

    @Test
    fun `still silent, the app rings itself, and again every minute for a quarter of an hour`() {
        world.systemRings = { false }
        ring()
        listen()
        assertEquals(1, world.ownRings)
        for (minute in 1..14) {
            val at = "2026-12-23T08:%02d".format(minute)
            assertTrue("$at: ${world.set}", at in world.set)
            world.now(at)
            world.process().rearm(Cause.alarm)
            listen()
        }
        assertEquals(15, world.ownRings)
        world.now("2026-12-23T08:15")
        world.process().rearm(Cause.alarm)
        listen()
        assertEquals(15, world.ownRings)
        assertEquals("it still stands", 1, world.shown.size)
        assertEquals("one dose, one line in the log", 1, world.log.read().size)
    }

    @Test
    fun `an answer ends the ringing and every further try`() {
        world.systemRings = { false }
        ring()
        world.whileItRings = { world.process().run { snooze(checkNotNull(rung(world.doseKey("2026-12-23T08:00")))) } }
        listen()
        assertTrue(world.stoppedByAnswer)
        assertFalse("${world.set}", nextTry in world.set)
        listen()
        assertEquals(1, world.ownRings)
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
        assertTrue("${world.set}", "2026-12-23T08:21" in world.set)
    }

    @Test
    fun `a dose that is not critical is left alone`() {
        world.systemRings = { false }
        ring(isCritical = false)
        listen()
        assertEquals(0, world.ownRings)
        assertFalse(nextTry in world.set)
    }

    @Test
    fun `a sound somebody has taken away stays away`() {
        world.systemRings = { false }
        world.muteCritical()
        ring()
        listen()
        assertEquals(0, world.ownRings)
        assertFalse(nextTry in world.set)
    }

    @Test
    fun `the phone counts as ringing only with an alarm, not with music`() {
        val audio = world.context.getSystemService(AudioManager::class.java)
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

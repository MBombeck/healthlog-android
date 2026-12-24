package dev.healthlog.android.app

import dev.healthlog.android.app.ReminderPermissionFlow.Step
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.util.InMemoryUserDefaults
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the app asks for a right: with the first medication that reminds, one after the other, and each once. */
class ReminderPermissionFlowTest {
    private val nothing = ReminderAccess(showsNotifications = false, showsDoses = true, ringsOnTime = false, isBatteryRestricted = false)
    private val shows = nothing.copy(showsNotifications = true)

    private fun step(hasReminders: Boolean = true, access: ReminderAccess = nothing, asks: Boolean = true, answered: Set<Step> = emptySet()) =
        ReminderPermissionFlow.step(hasReminders, access, asksForNotifications = asks, answered = answered)

    @Test
    fun `nothing is asked of somebody without a medication that reminds`() = assertNull(step(hasReminders = false))

    @Test
    fun `first the notifications, then to be on time, then nothing`() {
        assertEquals(Step.notifications, step())
        assertEquals(Step.onTime, step(access = shows))
        assertNull(step(access = shows.copy(ringsOnTime = true)))
    }

    @Test
    fun `to be on time is of no use to somebody who wants no notifications`() = assertNull(step(answered = setOf(Step.notifications)))

    @Test
    fun `an answer counts for good, also the one given in the system settings`() {
        val defaults = InMemoryUserDefaults()
        ReminderPermissionFlow.answer(Step.onTime, defaults)
        assertEquals(setOf(Step.onTime), ReminderPermissionFlow.answered(defaults))
        assertNull(step(access = shows, answered = ReminderPermissionFlow.answered(defaults)))
        assertNull("the system does not ask any more, so neither does the app", step(asks = false))
    }

    @Test
    fun `a later in the setup is not asked again for what was there already`() {
        val defaults = InMemoryUserDefaults()
        fun hasReason(reminding: Int, hasLoaded: Boolean = true) = ReminderPermissionFlow.hasReason(reminding, hasLoaded, defaults)
        assertTrue("nobody said later: the first one is the reason", hasReason(1))
        ReminderPermissionFlow.later(defaults)
        assertFalse("the list is not there yet", hasReason(0, hasLoaded = false))
        assertFalse("two came with the account", hasReason(2))
        assertFalse("and stay no reason after the next start", hasReason(2))
        assertTrue("a third one is", hasReason(3))
        assertFalse("one went", hasReason(1))
        assertTrue(hasReason(2))
    }

    @Test
    fun `a later without any medication is asked again with the first`() {
        val defaults = InMemoryUserDefaults()
        ReminderPermissionFlow.later(defaults)
        assertFalse(ReminderPermissionFlow.hasReason(0, hasLoaded = true, defaults))
        assertTrue(ReminderPermissionFlow.hasReason(1, hasLoaded = true, defaults))
    }

    /** The merged manifest is looked at in reminders.yml; here only that the line which takes it out is still there. */
    @Test
    fun `the build for Google Play does not ask for the exemption from the battery saving`() {
        val overlay = File("src/play/AndroidManifest.xml").readText()
        assertTrue(Regex("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS\"\\s+tools:node=\"remove\"").containsMatchIn(overlay))
        assertFalse("USE_EXACT_ALARM" in File("src/main/AndroidManifest.xml").readText())
    }
}

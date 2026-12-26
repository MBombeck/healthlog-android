package dev.healthlog.android.screens.settings

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.NotificationChannel
import dev.healthlog.android.models.NotificationPreference
import dev.healthlog.android.models.NotificationPreferencesPayload
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.screens.notifications.CompactRelativeDate
import dev.healthlog.android.screens.notifications.NotificationEventLocalization
import dev.healthlog.android.screens.notifications.ObstacleCard
import dev.healthlog.android.screens.notifications.visibleChannels
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgePrefStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LocalReminders
import dev.healthlog.android.stores.LowStockRunwayPrefStore
import dev.healthlog.android.stores.MoodReminder
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.connectLocalReminders
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notifications in the settings, the log of the reminders, and what the page of the medications says when one cannot come. */
class NotificationsCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private class Phone(private val access: ReminderAccess, private val entries: List<ReminderLog.Entry> = emptyList()) : LocalReminders {
        var tested = 0
        override suspend fun update(snapshot: ReminderSnapshot) = Unit
        override suspend fun updateMood(ownerID: String, reminder: MoodReminder?) = Unit
        override suspend fun replan() = Unit
        override suspend fun openDoses() = emptyList<DoseAlarm>()
        override suspend fun wordingChanged() = Unit
        override suspend fun clear() = Unit
        override suspend fun sayThatTheSessionEnded() = Unit
        override fun sayAlreadyTaken(already: MedicationAlreadyTaken) = true
        override suspend fun appOpened() = Unit
        override fun access() = access
        override val asksForNotifications = !access.showsNotifications
        override fun fix(obstacle: ReminderAccess.Obstacle) = Intent()
        override fun notificationSettings() = Intent()
        override suspend fun accessChanged() = Unit
        override suspend fun next(): Instant? = entries.firstOrNull()?.planned?.plusSeconds(3 * 24 * 60 * 60)
        override suspend fun logEntries() = entries
        override suspend fun logText() = ""
        override fun showTest() {
            tested += 1
        }
    }

    private val all = ReminderAccess(showsNotifications = true, showsDoses = true, ringsOnTime = true, isBatteryRestricted = false)

    private val saidBefore = NotificationPreferencesPayload(
        channels = listOf(
            NotificationChannel(id = "c1", type = "TELEGRAM", label = "Telegram", enabled = true, globallyEnabled = true),
            NotificationChannel(id = "c2", type = "NTFY", label = "ntfy", enabled = false, globallyEnabled = false),
        ),
        preferences = listOf(NotificationPreference("c1", "MEDICATION_LOW_STOCK", enabled = false)),
        eventTypes = listOf("MEDICATION_REMINDER", "MEDICATION_LOW_STOCK", "MEASUREMENT_ANOMALY", "SECURITY_ALERT"),
    )

    /** Until then the card of the events may still say that it loads. */
    private fun ComposeContentTestRule.waitForTheCache() =
        waitUntil(10_000) { onAllNodesWithTag("notifications.channel.c1.state").fetchSemanticsNodes().isNotEmpty() }

    /** Offline, with what the server said before in the cache. */
    private fun container(phone: LocalReminders, vararg path: Any): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaults = InMemoryUserDefaults()
        UserDefaults.standard = defaults
        LowStockRunwayPrefStore.setDays(7)
        MedicationCapabilities.record(setOf(MedicationCapability.snoozeSetting), defaults = defaults)
        val keychain = InMemoryKeychain(mapOf(KeychainKey.serverURL to "https://health.example.org"))
        return AppContainer(
            environment = AppEnvironment.resolve(keychain), keychain = keychain, defaults = defaults, networkPathMonitor = { it(NetworkPath(false)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { SWRCache.makeInMemory(context) }, webAuthenticationDriver = null,
        ).apply {
            runBlocking { swr.writeThrough(CacheKey.NotificationsPreferences, saidBefore) }
            connectLocalReminders(phone)
            appRouter.morePath.addAll(path)
        }
    }

    @Composable
    private fun More(container: AppContainer) = NavigationStack(container.appRouter.morePath, root = { MoreScreen(container) }, destination = { HlMoreDestinations(it, container) })

    @Test
    fun notifications() {
        val screen = capture("settings-notifications", before = { waitForTheCache() }) { More(remember { container(Phone(all), SettingsRoute.root, SettingsRoute.notifications) }) }
        assertTrue(screen.elements.any { it.id == "NotificationsScreen.lowStockThreshold" } && screen.elements.any { it.id == "NotificationsScreen.snoozeMinutes" })
        assertTrue(screen.elements.any { it.id == "notifications.event.c1.MEDICATION_REMINDER" })
    }

    @Test
    fun outOfRange() {
        capture("settings-notifications-range", before = {
            waitForTheCache()
            onNodeWithTag("NotificationsScreen.outOfRangeNudgeToggle").performScrollTo().performClick()
            onNodeWithTag("NotificationsScreen.outOfRangeNudgeDisclaimer").performScrollTo()
            waitForIdle()
            assertTrue("kept on this phone", ThresholdNudgePrefStore.isEnabled())
        }) { More(remember { container(Phone(all), SettingsRoute.root, SettingsRoute.notifications) }) }
    }

    @Test
    fun notificationsEnd() {
        val phone = Phone(all)
        capture("settings-notifications-end", before = {
            waitForTheCache()
            onNodeWithTag("notifications.test").performScrollTo().performClick()
            onNodeWithTag("notifications.systemSettings").performScrollTo()
        }) { More(remember { container(phone, SettingsRoute.root, SettingsRoute.notifications) }) }
        assertEquals(1, phone.tested)
    }

    @Test
    fun notificationsOff() {
        val screen = capture("settings-notifications-off", before = { waitForTheCache() }) { More(remember { container(Phone(all.copy(showsNotifications = false)), SettingsRoute.root, SettingsRoute.notifications) }) }
        assertTrue(screen.elements.any { it.id == "notifications.systemPermission.request" })
    }

    @Test
    fun reminderLog() {
        val eight = Instant.parse("2026-12-20T07:00:00Z")
        val entries = listOf(
            ReminderLog.Entry(eight, eight.plusSeconds(3), ReminderLog.Way.exact, ReminderLog.Cause.alarm, ReminderLog.Outcome.shown),
            ReminderLog.Entry(eight.plusSeconds(43_200), eight.plusSeconds(44_000), ReminderLog.Way.inexact, ReminderLog.Cause.alarm, ReminderLog.Outcome.shown),
            ReminderLog.Entry(eight.plusSeconds(86_400), eight.plusSeconds(86_402), null, ReminderLog.Cause.alarm, ReminderLog.Outcome.shownLocked),
            ReminderLog.Entry(eight.plusSeconds(129_600), eight.plusSeconds(150_000), ReminderLog.Way.exact, ReminderLog.Cause.boot, ReminderLog.Outcome.missed),
        )
        val screen = capture("settings-reminder-log") { More(remember { container(Phone(all, entries), SettingsRoute.root, SettingsRoute.notifications, SettingsRoute.reminderLog) }) }
        assertTrue(screen.elements.any { it.id == "reminders.log.share" })
    }

    @Test
    fun obstacles() {
        capture("reminder-obstacles") { HLPage { for (obstacle in ReminderAccess.Obstacle.entries) ObstacleCard(obstacle, onFix = {}) } }
    }

    @Test
    fun `what is listed, in which order and in how few words`() {
        assertEquals(
            listOf("DAILY_BRIEFING", "MEDICATION_REMINDER", "SYSTEM_ALERT"),
            NotificationEventLocalization.listed(listOf("SYSTEM_ALERT", "MEDICATION_INTAKE_SYNC", "SOMETHING_NEW", "MEDICATION_REMINDER", "DAILY_BRIEFING")),
        )
        fun channel(type: String) = NotificationChannel(id = type, type = type, label = type, enabled = true, globallyEnabled = true)
        assertEquals(listOf("APNS", "NTFY", "NEW"), visibleChannels(listOf("NEW", "WEB_PUSH", "NTFY", "APNS").map(::channel)).map { it.type })
        val payload = NotificationPreferencesPayload(listOf(channel("NTFY")), listOf(NotificationPreference("NTFY", "MOOD_REMINDER", true)), listOf("MOOD_REMINDER"))
        assertTrue(payload.effectiveEnabled("NTFY", "MOOD_REMINDER") && !payload.effectiveEnabled("NTFY", "DAILY_BRIEFING") && payload.effectiveEnabled("NTFY", "SOMETHING_NEW"))
        val now = HLClock.now()
        assertEquals(5, listOf(10L, 600, 7200, 200_000, 2_000_000).map { CompactRelativeDate.string(now.minusSeconds(it), relativeTo = now) }.distinct().size)
    }
}

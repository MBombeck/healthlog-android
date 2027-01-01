package dev.healthlog.android.services

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.ReminderLog.Cause
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.StringCatalogue
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the manifest promises the system, and what stands behind it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = ReminderTestApplication::class)
class ReminderReceiversTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val packages: PackageManager = context.packageManager

    private val words = Localized.catalogue

    @Before
    fun nameTheKeys() {
        Localized.catalogue = StringCatalogue { key, _ -> "text of $key" }
    }

    @After
    fun forgetWords() {
        Localized.catalogue = words
    }

    private fun receiver(type: Class<*>): ActivityInfo = packages.getReceiverInfo(ComponentName(context, type), PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE)

    @Test
    fun `everything that deletes or moves alarms sets them anew`() {
        val causes = mapOf(
            "android.intent.action.LOCKED_BOOT_COMPLETED" to Cause.lockedBoot, "android.intent.action.BOOT_COMPLETED" to Cause.boot,
            "android.intent.action.MY_PACKAGE_REPLACED" to Cause.update, "android.intent.action.TIME_SET" to Cause.clock,
            "android.intent.action.TIMEZONE_CHANGED" to Cause.timeZone, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" to Cause.access,
        )
        for ((action, cause) in causes) {
            val found = packages.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE)
                .map { it.activityInfo.name }
            assertTrue("$action: $found", ReminderRestoreReceiver::class.java.name in found)
            assertEquals(cause, ReminderRestoreReceiver.cause(action))
        }
        assertNull("nothing else", ReminderRestoreReceiver.cause("android.intent.action.VIEW"))
    }

    @Test
    fun `nobody outside may ring, answer or restore, and only what is neutral runs before the first unlock`() {
        for (type in listOf(DoseAlarmReceiver::class.java, ReminderRestoreReceiver::class.java, DoseActionReceiver::class.java, MoodActionReceiver::class.java)) assertFalse(type.name, receiver(type).exported)
        assertTrue(receiver(DoseAlarmReceiver::class.java).directBootAware)
        assertTrue(receiver(ReminderRestoreReceiver::class.java).directBootAware)
        assertFalse(receiver(DoseActionReceiver::class.java).directBootAware || receiver(MoodActionReceiver::class.java).directBootAware)
    }

    @Test
    fun `each kind of notification once, and with a name`() {
        NotificationChannels.create(context)
        val ids = NotificationChannels.entries.map { it.id }
        assertEquals(ids.distinct(), ids)
        val channels = context.getSystemService(android.app.NotificationManager::class.java).notificationChannels
        assertEquals(ids.sorted(), channels.map { it.id }.sorted())
        assertTrue(channels.all { it.name.startsWith("text of ") })
        val critical = channels.single { it.id == NotificationChannels.criticalDose.id }
        assertEquals(android.media.AudioAttributes.USAGE_ALARM, critical.audioAttributes.usage)
    }

    @Test
    fun `every obstacle has a way out, and each build its own`() {
        val reader = ReminderAccessReader(context)
        assertTrue("the library declares it, the build for Google Play takes it out", reader.mayAskForExemption)
        val ways = ReminderAccess.Obstacle.entries.associateWith { reader.fix(it).action }
        assertEquals(
            mapOf(
                ReminderAccess.Obstacle.notificationsOff to Settings.ACTION_APP_NOTIFICATION_SETTINGS, ReminderAccess.Obstacle.dosesOff to Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,
                ReminderAccess.Obstacle.batteryRestricted to Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ReminderAccess.Obstacle.notOnTime to Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                ReminderAccess.Obstacle.criticalSilent to Settings.ACTION_SOUND_SETTINGS,
            ),
            ways,
        )
    }

    /** What is tempting and stays out. Read from the merged manifest, so a library cannot bring it in. */
    @Test
    fun `the reminders ask for nothing beyond what they need`() {
        val asked = packages.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        val needed = listOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.SCHEDULE_EXACT_ALARM, Manifest.permission.RECEIVE_BOOT_COMPLETED, Manifest.permission.VIBRATE, Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        assertEquals("missing", emptyList<String>(), needed - asked)
        val forbidden = listOf(
            Manifest.permission.USE_EXACT_ALARM, Manifest.permission.USE_FULL_SCREEN_INTENT, Manifest.permission.ACCESS_NOTIFICATION_POLICY,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION, Manifest.permission.SYSTEM_ALERT_WINDOW, "android.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING",
        )
        assertEquals("forbidden", emptyList<String>(), forbidden.filter { it in asked })
    }

    @Test
    fun `one file sets alarms`() {
        val root = File("..").canonicalFile
        val found = root.walk().onEnter { it.name != "build" && !it.name.startsWith(".") }
            .filter { it.extension == "kt" && "/src/main/" in it.path && "AlarmManager::class" in it.readText() }
            .map { it.name }.toList()
        assertEquals(listOf("DoseAlarmScheduler.kt"), found)
    }
}

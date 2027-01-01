package dev.healthlog.android.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import dev.healthlog.android.models.ReminderAccess

/** What the phone allows the reminders, and the page of the system where that is changed. */
class ReminderAccessReader(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** [remindsCritically]: a critical dose uses a kind of notification of its own, which matters only while there is one. */
    fun read(remindsCritically: Boolean = false): ReminderAccess = ReminderAccess(
        showsNotifications = notifications.areNotificationsEnabled(),
        showsDoses = !NotificationChannels.dose.isOff(context),
        ringsOnTime = DoseAlarmScheduler(context).canBeExact,
        isBatteryRestricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
        showsCriticalDoses = !remindsCritically || !NotificationChannels.criticalDose.isOff(context),
        silencesCriticalDoses = remindsCritically && lastingSilence() != null,
    )

    /** A call ends by itself. */
    private fun lastingSilence(): CriticalSilence? = PhoneAlarmSound(context).wantedSilence().takeIf { it != CriticalSilence.call }

    /** Whether the system still has a question to show. From Android 13 on, and only until it was answered with no twice. */
    val asksForNotifications: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /**
     * The way out of [obstacle]. The build for GitHub asks for the exemption
     * from the battery saving, one tap that settles the refresh in the
     * background as well. The one for Google Play may not and leads to
     * "Alarms & reminders". Which one this is stands in the manifest.
     */
    @SuppressLint("BatteryLife", "InlinedApi") // Its manifest line is taken out of the build for Google Play; the second page exists wherever this obstacle does.
    fun fix(obstacle: ReminderAccess.Obstacle): Intent = when (obstacle) {
        ReminderAccess.Obstacle.notificationsOff -> notificationSettings()
        ReminderAccess.Obstacle.dosesOff -> settings(if (NotificationChannels.dose.isOff(context)) NotificationChannels.dose else NotificationChannels.criticalDose)
        // The volumes, and on the same page the way to "Do not disturb".
        ReminderAccess.Obstacle.criticalSilent ->
            if (lastingSilence() == CriticalSilence.soundTakenAway) settings(NotificationChannels.criticalDose) else Intent(Settings.ACTION_SOUND_SETTINGS)
        ReminderAccess.Obstacle.batteryRestricted -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page)
        ReminderAccess.Obstacle.notOnTime ->
            if (mayAskForExemption) {
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, page)
            } else {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, page)
            }
    }

    private fun settings(kind: NotificationChannels): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, kind.id)

    fun notificationSettings(): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    internal val mayAskForExemption: Boolean
        get() = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().contains(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)

    /** The first lines of the log, so whoever reads it knows the phone. Nothing in it names the person. */
    fun about(): List<String> {
        val access = read(remindsCritically = true)
        val exempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        return listOf(
            "HealthLog $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})",
            "notifications ${access.showsNotifications}, doses ${access.showsDoses}, critical ${access.showsCriticalDoses}, critical silent ${access.silencesCriticalDoses}, on time ${access.ringsOnTime}, " +
                "battery exempt $exempt, battery restricted ${access.isBatteryRestricted}",
        )
    }

    private val page: Uri
        get() = Uri.fromParts("package", context.packageName, null)
}

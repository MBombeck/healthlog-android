package dev.healthlog.android.services

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import dev.healthlog.android.cache.ReminderLog
import java.time.Instant

/** The only place that talks to `AlarmManager`. Sets and takes back, and decides nothing about doses. */
class DoseAlarmScheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** By "Alarms & reminders", or because the app is exempt from the battery saving. Before Android 12 every app may. */
    val canBeExact: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    /**
     * A normal dose rings on time also while the phone sleeps. A critical one
     * is set as an alarm clock, which not even a restricted app is refused.
     * Without the right to either, the phone rings when it sees fit, up to an
     * hour late, and the page of the medications says so.
     */
    fun set(id: String, at: Instant, isCritical: Boolean): ReminderLog.Way {
        val ring = ring(id, PendingIntent.FLAG_UPDATE_CURRENT) ?: return ReminderLog.Way.inexact
        val moment = at.toEpochMilli()
        if (canBeExact) {
            // Taken away between the question and the call: then the last way below is left.
            try {
                if (isCritical) {
                    alarms.setAlarmClock(AlarmManager.AlarmClockInfo(moment, DoseNotification.openApp(context)), ring)
                    return ReminderLog.Way.alarmClock
                }
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, moment, ring)
                return ReminderLog.Way.exact
            } catch (_: SecurityException) {
                HLLog.notifications.warning("The right to exact alarms went while an alarm was set")
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, moment, ring)
        return ReminderLog.Way.inexact
    }

    fun cancel(id: String) {
        val ring = ring(id, PendingIntent.FLAG_NO_CREATE) ?: return
        alarms.cancel(ring)
        ring.cancel()
    }

    /** The id makes it a different one for each moment. It carries nothing else, the store knows the doses. */
    private fun ring(id: String, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, intent(context, id), flag or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val action = "dev.healthlog.android.DOSE_ALARM"

        fun intent(context: Context, id: String): Intent =
            Intent(context, DoseAlarmReceiver::class.java).setAction(action).setData(Uri.fromParts("dose-alarm", id, null))
    }
}

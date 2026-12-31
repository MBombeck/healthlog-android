package dev.healthlog.android.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import dev.healthlog.android.platform.R
import dev.healthlog.android.util.localized

/** What the sync of the health data says outside of the app: that it is at work, and once when it needs somebody. */
internal class HealthSyncNotification(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** Android asks for it as long as the first import runs. [stop] ends the run, the next one goes on from there. */
    fun progress(stop: PendingIntent): Notification = Notification.Builder(context, NotificationChannels.healthSync.id)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(localized("android.health.running"))
        .setContentIntent(DoseNotification.openApp(context))
        .setOngoing(true)
        .setProgress(0, 0, true)
        .addAction(Notification.Action.Builder(null as Icon?, localized("Cancel"), stop).build())
        .build()

    /** Whether [show] shows anything: the person can switch off the notifications of the app, or this channel alone. */
    val isHeard: Boolean
        get() = notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(NotificationChannels.notices.id)?.importance != NotificationManager.IMPORTANCE_NONE

    fun show(problem: HealthSyncProgress.Problem) = notifications.notify(
        tag, problemID,
        Notification.Builder(context, NotificationChannels.notices.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized("android.health.problem.title"))
            .setContentText(problem.message)
            .setStyle(Notification.BigTextStyle().bigText(problem.message))
            .setContentIntent(DoseNotification.openApp(context))
            .setAutoCancel(true)
            .build(),
    )

    fun withdraw() = notifications.cancel(tag, problemID)

    private companion object {
        const val tag = "health-sync"
        const val problemID = 2
    }
}

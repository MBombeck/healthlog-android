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

    fun show(problem: HealthSyncProgress.Problem) = notifications.notify(
        tag, problemID,
        Notification.Builder(context, NotificationChannels.notices.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized("android.health.problem.title"))
            .setContentText(text(problem))
            .setStyle(Notification.BigTextStyle().bigText(text(problem)))
            .setContentIntent(DoseNotification.openApp(context))
            .setAutoCancel(true)
            .build(),
    )

    fun withdraw() = notifications.cancel(tag, problemID)

    companion object {
        private const val tag = "health-sync"
        private const val problemID = 2

        fun text(problem: HealthSyncProgress.Problem): String = when (problem) {
            HealthSyncProgress.Problem.disconnected -> localized("android.health.problem.disconnected")
            HealthSyncProgress.Problem.notAllowed -> localized("android.health.problem.notAllowed")
            HealthSyncProgress.Problem.noBackground -> localized("android.health.problem.noBackground")
            HealthSyncProgress.Problem.healthConnectMissing -> localized("android.health.problem.healthConnect")
            HealthSyncProgress.Problem.appTooOld -> localized("android.health.problem.appTooOld")
        }
    }
}

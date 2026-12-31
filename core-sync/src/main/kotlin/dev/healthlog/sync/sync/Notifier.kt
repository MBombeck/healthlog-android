package dev.healthlog.sync.sync

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dev.healthlog.sync.SyncHost

/** What the sync says outside of the app. Words and channels belong to the app around it, see [dev.healthlog.sync.SyncEnvironment]. */
object Notifier {
    const val PROGRESS_ID = 42

    fun problem(context: Context, code: String) {
        SyncHost.of(context)?.environment?.showProblem(code)
    }

    fun clearProblem(context: Context) {
        SyncHost.of(context)?.environment?.clearProblem()
    }

    /** Whether [problem] shows anything. */
    fun heard(context: Context): Boolean = SyncHost.of(context)?.environment?.hearsProblems() ?: false

    fun progress(context: Context): Notification =
        checkNotNull(SyncHost.of(context)) { "a run without its app" }.environment.progressNotification(pause(context))

    internal fun pause(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, SyncReceiver::class.java).setAction(SyncReceiver.PAUSE), PendingIntent.FLAG_IMMUTABLE,
    )
}

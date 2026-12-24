package dev.healthlog.sync.sync

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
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

    /** [stop] ends the run at work. The next one goes on from there. */
    fun progress(context: Context, stop: PendingIntent): Notification =
        checkNotNull(SyncHost.of(context)) { "a run without its app" }.environment.progressNotification(stop)
}

package dev.healthlog.sync.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.healthlog.sync.SyncHost
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "Pause" in the notification of the first import, and the moment after an app update. */
class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = SyncHost.of(context) ?: return
        val done: PendingResult? = goAsync()
        app.scope.launch {
            try {
                when (intent.action) {
                    PAUSE -> SyncWorker.pauseImport(context)
                    // Android keeps the hourly run through an update as the old
                    // version planned it, and nobody may open the app for months.
                    // Not at every start of the process: a run starts it too, and
                    // planning a run anew just before it begins takes it off the list.
                    Intent.ACTION_MY_PACKAGE_REPLACED -> if (app.appState.status.first().paired) SyncWorker.schedulePeriodic(context)
                }
            } finally {
                done?.finish()
            }
        }
    }

    companion object {
        const val PAUSE = "dev.healthlog.sync.PAUSE_IMPORT"
    }
}

package dev.healthlog.android.app

import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.ExportStore
import dev.healthlog.android.stores.foregroundDashboardSummary
import dev.healthlog.android.stores.foregroundDrainOutboxIfReachable
import dev.healthlog.android.stores.foregroundInsightsWarm
import dev.healthlog.android.stores.foregroundNetworkRevalidate
import dev.healthlog.android.stores.healthSyncAppOpened
import dev.healthlog.android.stores.noteGivenUpUploads
import dev.healthlog.android.stores.reconcilePendingWebDeletion
import dev.healthlog.android.stores.revalidateDoseStateOnOpen
import dev.healthlog.android.stores.startMedicationFreshnessCheck
import dev.healthlog.android.stores.sweepReportFilesOnForeground
import dev.healthlog.android.stores.sweepSWRCacheOnForeground
import dev.healthlog.android.util.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What happens each time the app comes back to the front, in one pass. A new
 * pass ends the one before, and so does a change of the account. The members of
 * iOS that belong to areas this app does not have yet are left out; each comes
 * with its package. The gate of the cycle needs none: it is read, not kept.
 */
class ForegroundCoordinator(private val container: AppContainer) {
    private var pass: Job? = null

    fun begin() {
        // Before the pass and outside of it: a dose state that is too old rests until the server has answered.
        Task { container.revalidateDoseStateOnOpen() }
        // Somebody went to the browser to delete the account: is it gone?
        Task { container.authStore.reconcilePendingWebDeletion() }
        val previous = pass
        pass = Task {
            previous?.cancelAndJoin()
            val authenticated = container.authStore.phase is AuthStore.Phase.Authenticated
            if (authenticated) {
                launch {
                    container.startMedicationFreshnessCheck()
                    container.medicationsStore.loadOnForeground()
                }
                launch { container.foregroundDashboardSummary() }
                launch { container.foregroundNetworkRevalidate(authenticated = true) }
                launch { container.foregroundDrainOutboxIfReachable() }
                launch { container.noteGivenUpUploads(isInFront = true) }
                launch { container.foregroundInsightsWarm() }
                // Once a minute at most. Yesterday's mood must not stand there as today's.
                launch { container.moodStore.revalidateIfStale() }
                launch { container.healthSyncAppOpened() }
                launch { container.localReminders?.refreshMoodReminderHour() }
            }
            container.sweepSWRCacheOnForeground()
            container.sweepReportFilesOnForeground()
            // Exported files hold the whole record in plain text.
            withContext(Dispatchers.IO) { ExportStore.sweepOldFiles() }
        }
    }

    /** The account changed: what a pass of the old one still brings is too late. */
    fun retire() {
        pass?.cancel()
        pass = null
    }
}

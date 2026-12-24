package dev.healthlog.android.services

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.stores.refreshForReminders
import dev.healthlog.android.util.tryOrNull
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the reminders ask of the background. */
interface ReminderBackground {
    /** While there is something to remind of. */
    fun keepRefreshing(isNeeded: Boolean)

    /** An answer lies in the outbox. */
    fun sendSoon()

    companion object {
        val none = object : ReminderBackground {
            override fun keepRefreshing(isNeeded: Boolean) = Unit
            override fun sendSoon() = Unit
        }
    }
}

class WorkManagerReminders(private val context: Context) : ReminderBackground {
    /**
     * Every hour. Brings what was recorded elsewhere, and sets the alarms anew:
     * whoever takes back "Alarms & reminders" ends the app and deletes its
     * alarms, and nothing tells it. A job needs no such right, so it survives
     * that and heals it. It also runs without a network, for the same reason.
     */
    override fun keepRefreshing(isNeeded: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!isNeeded) {
            manager.cancelUniqueWork(refresh)
            return
        }
        manager.enqueueUniquePeriodicWork(refresh, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderRefreshWorker>(1, TimeUnit.HOURS).build())
    }

    /** With the next connection, and ahead of what can wait. The button itself sends as well, and while it does the job comes back later. */
    override fun sendSoon() {
        val request = OneTimeWorkRequestBuilder<ReminderRefreshWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(send)
            // Before Android 12 this would show a notification of its own.
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(send, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        internal const val refresh = "reminders.refresh"
        internal const val send = "reminders.send"
    }
}

/** Both jobs do the same: send what waits, ask what changed, plan again. */
class ReminderRefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val container = withContext(Dispatchers.Main) { applicationContext.openContainer() }
        val isDone = tryOrNull { withTimeoutOrNull(4.minutes) { container?.refreshForReminders() } }
        // In any case, whatever the server said.
        DoseReminders.of(applicationContext).rearm(ReminderLog.Cause.refresh)
        return refreshOutcome(isDone, tags)
    }
}

/** Only the answer that waits asks for another try; the hour comes by itself. Null: nobody knows, the time ran out or something failed. */
internal fun refreshOutcome(isDone: Boolean?, tags: Set<String>): ListenableWorker.Result =
    if (isDone != true && WorkManagerReminders.send in tags) ListenableWorker.Result.retry() else ListenableWorker.Result.success()

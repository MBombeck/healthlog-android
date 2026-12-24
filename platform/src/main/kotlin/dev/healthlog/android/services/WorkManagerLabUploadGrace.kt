package dev.healthlog.android.services

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.healthlog.android.repositories.LabUploadGraceProviding
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * `UIKitLabUploadGrace`. Android freezes an app soon after it was left, but not
 * while a job of the app runs: this one does nothing and lasts as long as the
 * upload. The time is over when the system ends the job, after ten minutes at
 * the latest.
 */
class WorkManagerLabUploadGrace(private val context: Context) : LabUploadGraceProviding {
    override suspend fun begin(name: String, onExpiry: () -> Unit): suspend () -> Unit {
        val request = OneTimeWorkRequestBuilder<LabUploadGraceWorker>().addTag(name).build()
        val hold = LabUploadGraceWorker.Hold(onExpiry)
        LabUploadGraceWorker.holds[request.id] = hold
        WorkManager.getInstance(context).enqueue(request)
        return {
            LabUploadGraceWorker.holds.remove(request.id)
            hold.ended.complete(Unit)
        }
    }
}

class LabUploadGraceWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    internal class Hold(val onExpiry: () -> Unit) {
        val ended = CompletableDeferred<Unit>()
    }

    /** Started anew after the end of the process it finds nothing to wait for. */
    override suspend fun doWork(): Result {
        val hold = holds[id] ?: return Result.success()
        try {
            hold.ended.await()
        } catch (stopped: CancellationException) {
            // In front the upload goes on without a job.
            if (!isInFront()) hold.onExpiry()
            throw stopped
        }
        return Result.success()
    }

    internal companion object {
        val holds = ConcurrentHashMap<UUID, Hold>()

        /** A test says it itself. */
        @Volatile
        var isInFront: () -> Boolean = {
            val state = RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(state)
            state.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
    }
}

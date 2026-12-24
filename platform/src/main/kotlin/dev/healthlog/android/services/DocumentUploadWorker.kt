package dev.healthlog.android.services

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Takes up an upload that broke off when Android ended the app. It is asked for
 * with every upload and begins a few minutes later: by then most of them are
 * done and it finds nothing. The app builds its container before any worker
 * runs, so [uploads] is there also in a process that was started for this.
 */
class DocumentUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = if (uploads?.resume() == false) Result.retry() else Result.success()

    companion object {
        private const val name = "document-uploads"

        @Volatile
        private var uploads: DocumentUploads? = null

        fun attach(uploads: DocumentUploads, context: Context) {
            this.uploads = uploads
            uploads.schedule = { schedule(context.applicationContext) }
        }

        private fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<DocumentUploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(5, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            // A new upload starts the wait anew: the job has to come after the last of them.
            WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

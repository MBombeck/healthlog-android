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
 * Sees every upload through. It is asked for with each one and runs beside it,
 * so the app goes on although it was left. If Android ends the app all the
 * same, the job is started again and sends what was left behind. The app builds
 * its container before any worker runs, so [uploads] is there also in a process
 * that was started for this.
 */
class DocumentUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = if (uploads?.finish() == false) Result.retry() else Result.success()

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
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            // A new upload also ends the wait of one that is to be tried again later. The new job sees to both.
            WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

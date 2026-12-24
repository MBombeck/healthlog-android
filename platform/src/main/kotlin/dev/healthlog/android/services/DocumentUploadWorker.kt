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
    override suspend fun doWork(): Result {
        if (uploads?.finish() != false) return Result.success()
        if (later in tags) return Result.retry()
        retryLater(applicationContext)
        return Result.success()
    }

    companion object {
        internal const val name = "document-uploads"
        internal const val later = "document-uploads-later"

        @Volatile
        private var uploads: DocumentUploads? = null

        fun attach(uploads: DocumentUploads, context: Context) {
            this.uploads = uploads
            uploads.schedule = { schedule(context.applicationContext) }
        }

        /**
         * Without a condition. A network without the internet, such as the one
         * at home with the server in it, never counts as connected for the
         * system, and the job that keeps the app going would not begin.
         */
        private fun schedule(context: Context) {
            // A new upload takes the place of the last job. The new one sees to both.
            WorkManager.getInstance(context)
                .enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<DocumentUploadWorker>().build())
        }

        /** With the next network, and with growing pauses. The app sends what is left as well whenever it reaches the server. */
        private fun retryLater(context: Context) {
            val request = OneTimeWorkRequestBuilder<DocumentUploadWorker>()
                .addTag(later)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(later, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

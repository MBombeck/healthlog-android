package dev.healthlog.android.util

import dev.healthlog.android.models.ServerSyncStateDTO
import dev.healthlog.android.repositories.SyncStateRepository
import kotlinx.coroutines.withTimeoutOrNull

/** The check whether the medications changed must not keep anyone waiting. */
object MedicationFreshnessDeadline {
    const val seconds = 5.0

    /** Null when it fails or takes longer. The late request is cancelled. */
    suspend fun handshake(repository: SyncStateRepository): ServerSyncStateDTO? = run(seconds) { repository.handshake() }

    suspend fun <T : Any> run(seconds: Double, work: suspend () -> T): T? =
        withTimeoutOrNull((seconds * 1000).toLong()) { tryOrNull { work() } }
}

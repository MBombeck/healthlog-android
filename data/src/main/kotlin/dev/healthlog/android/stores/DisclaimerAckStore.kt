package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.DisclaimerAckRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** Whether the medical notice was confirmed. Only the server knows; nothing is kept here. */
class DisclaimerAckStore(private val repo: DisclaimerAckRepository) : LogoutClearable {
    var isAcknowledged by mutableStateOf(false)
        private set

    /** The page waits for it, so it never flashes before the server answered. */
    var hasLoaded by mutableStateOf(false)
        private set
    var isAcknowledging by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** An error leaves what is known, so a weak network never brings the page up. */
    suspend fun refresh() {
        error = null
        try {
            isAcknowledged = repo.fetchAcknowledgedAt() != null
            hasLoaded = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (err: Exception) {
            error = err as? HLError ?: HLError.Unknown(err.toString())
        }
    }

    suspend fun acknowledge() {
        if (isAcknowledging) return
        isAcknowledging = true
        error = null
        try {
            repo.acknowledge(version = clientDisclaimerVersion)
            isAcknowledged = true
            hasLoaded = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (err: Exception) {
            error = err as? HLError ?: HLError.Unknown(err.toString())
        } finally {
            isAcknowledging = false
        }
    }

    override fun clearOnLogout() {
        isAcknowledged = false
        hasLoaded = false
        isAcknowledging = false
        error = null
    }

    companion object {
        /** The version of the text this app shows. Goes up with a change of substance. */
        const val clientDisclaimerVersion = "2026-06-18"

        /** The page comes up only on a clear "not confirmed". */
        fun shouldGate(hasLoaded: Boolean, isAcknowledged: Boolean): Boolean = hasLoaded && !isAcknowledged
    }
}

// omitted: uiTestForcedAcknowledgment, seedForTesting: tests go through the server

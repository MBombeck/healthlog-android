package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.DiabetesRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** Whether the tighter glucose bands are on, for the whole app. */
class DiabetesStore(private val repo: DiabetesRepository) : LogoutClearable {
    /** Null until the server has said it once. */
    var hasDiabetes: Boolean? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    private var lastFetchedAt: Instant? = null

    /** Not within a minute of the last answer, unless [force]. */
    suspend fun refresh(force: Boolean = false) {
        val last = lastFetchedAt
        if (!force && last != null && HLClock.now().timeIntervalSince(last) < staleAfter && hasDiabetes != null) return
        isLoading = true
        error = null
        try {
            hasDiabetes = repo.fetch().hasDiabetes
            lastFetchedAt = HLClock.now()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    /** The switch moves at once and comes back when the server refuses. */
    suspend fun setHasDiabetes(enabled: Boolean): Boolean {
        if (hasDiabetes == enabled) return true
        val previous = hasDiabetes
        hasDiabetes = enabled
        return try {
            hasDiabetes = repo.update(hasDiabetes = enabled).hasDiabetes
            lastFetchedAt = HLClock.now()
            error = null
            true
        } catch (cancellation: CancellationException) {
            hasDiabetes = previous
            throw cancellation
        } catch (failure: Exception) {
            hasDiabetes = previous
            error = failure.asHLError()
            false
        }
    }

    override fun clearOnLogout() {
        hasDiabetes = null
        lastFetchedAt = null
        error = null
    }

    private companion object {
        /** Seconds. */
        const val staleAfter = 60.0
    }
}
// omitted: seedForTesting: the tests answer the request

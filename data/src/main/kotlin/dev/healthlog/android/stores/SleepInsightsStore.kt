package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.SleepRhythmDTO
import dev.healthlog.android.models.SleepStageBreakdownDTO
import dev.healthlog.android.repositories.SleepInsightsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** What stands under the nights. The two reads do not take each other along. */
class SleepInsightsStore : LogoutClearable {
    var rhythm: SleepRhythmDTO? by mutableStateOf(null)
        private set
    var breakdown: SleepStageBreakdownDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** Something failed and there is nothing to show. */
    var loadFailed by mutableStateOf(false)
        private set
    private var hasLoaded = false

    suspend fun load(repo: SleepInsightsRepository?, force: Boolean = false) {
        if (repo == null || (hasLoaded && !force)) return
        repo.cachedRhythmPayload()?.let { rhythm = it }
        repo.cachedStageBreakdown()?.let { breakdown = it }
        isLoading = rhythm == null && breakdown == null
        try {
            coroutineScope {
                val rhythmOutcome = async { attempt { repo.rhythm() } }
                val breakdownOutcome = async { attempt { repo.stageBreakdown() } }
                val rhythmResult = rhythmOutcome.await()
                val breakdownResult = breakdownOutcome.await()
                if (rhythmResult.succeeded) rhythm = rhythmResult.value
                if (breakdownResult.succeeded) breakdown = breakdownResult.value
                loadFailed = !(rhythmResult.succeeded && breakdownResult.succeeded) && rhythm == null && breakdown == null
            }
            // Not when the page went before the answer: the way back asks again.
            hasLoaded = true
        } finally {
            isLoading = false
        }
    }

    override fun clearOnLogout() {
        rhythm = null
        breakdown = null
        isLoading = false
        loadFailed = false
        hasLoaded = false
    }

    /** "Nothing" is an answer, a failure is not. */
    private data class Outcome<Value>(val value: Value?, val succeeded: Boolean)

    private suspend fun <T> attempt(operation: suspend () -> T?): Outcome<T> = try {
        Outcome(value = operation(), succeeded = true)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        Outcome(value = null, succeeded = false)
    }
}

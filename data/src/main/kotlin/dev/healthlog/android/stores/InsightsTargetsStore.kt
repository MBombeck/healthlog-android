package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/** The target ranges. */
class InsightsTargetsStore(private val repo: InsightsTargetsRepository) : LogoutClearable {
    var response: InsightsTargetsResponseDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastLoadedAt: Instant? by mutableStateOf(null)
        private set
    private var inFlight: Job? = null

    val targets: List<InsightsTargetsResponseDTO.TargetItem>
        get() = response?.targets.orEmpty()
    val pageSummary: InsightsTargetsResponseDTO.PageSummary?
        get() = response?.pageSummary

    /** One request for everybody who asks at the same moment. */
    suspend fun load() {
        inFlight?.let { return it.join() }
        val task = Task { performLoad() }
        inFlight = task
        // Not after the `join`: it ends with the page that waits, and the handle would stay.
        task.invokeOnCompletion { if (inFlight === task) inFlight = null }
        task.join()
    }

    /** Not when they came within [maxAge] seconds: a metric without a target is missing from a new answer too. */
    suspend fun loadIfAged(maxAge: Double = LoadFreshness.returnInterval) {
        val last = lastLoadedAt
        if (last != null && HLClock.now().timeIntervalSince(last) < maxAge) return
        load()
    }

    private suspend fun performLoad() {
        isLoading = true
        error = null
        try {
            response = repo.fetch()
            lastLoadedAt = HLClock.now()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    /** After an edit: never the answer of a request that began before it. */
    suspend fun refresh() {
        inFlight?.join()
        load()
    }

    fun target(forType: String): InsightsTargetsResponseDTO.TargetItem? = targets.firstOrNull { it.type == forType }

    /** iOS lets a request go on, whose answer would then be the last account's. */
    override fun clearOnLogout() {
        inFlight?.cancel()
        inFlight = null
        response = null
        error = null
        lastLoadedAt = null
        isLoading = false
    }
}

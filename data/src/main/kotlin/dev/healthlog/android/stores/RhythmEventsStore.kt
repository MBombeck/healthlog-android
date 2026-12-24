package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.repositories.RhythmEventsRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

class RhythmEventsStore(private val repo: RhythmEventsRepository) : LogoutClearable {
    var response: RhythmEventsDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** Newest first. Empty on every way to nothing: then there is no card. */
    val events: List<RhythmEventsDTO.Event>
        get() = response?.takeIf { it.hasEvents }?.events.orEmpty()

    suspend fun load() {
        isLoading = true
        error = null
        try {
            response = repo.fetch()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load()

    override fun clearOnLogout() {
        response = null
        isLoading = false
        error = null
    }
}

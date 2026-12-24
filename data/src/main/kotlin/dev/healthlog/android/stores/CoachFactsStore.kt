package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CoachFactDTO
import dev.healthlog.android.repositories.CoachFactsRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** What the coach remembers about a person. */
class CoachFactsStore(private val repo: CoachFactsRepository) : LogoutClearable {
    var facts: List<CoachFactDTO> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isCoachDisabled by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    var didLoad by mutableStateOf(false)
        private set

    /** In the order of the server, a group where its first line stands. */
    val groupedByCategory: List<Pair<String, List<CoachFactDTO>>>
        get() = facts.groupBy { it.category }.toList()

    val isEmpty: Boolean
        get() = facts.isEmpty()

    suspend fun load() {
        isLoading = true
        try {
            act(localized("Couldn't load what the assistant knows. Please try again.")) {
                facts = repo.list()
                isCoachDisabled = false
            }
        } finally {
            isLoading = false
            didLoad = true
        }
    }

    /** One that is gone already leaves the list too. */
    suspend fun forget(fact: CoachFactDTO) = act(localized("Couldn't forget that. Please try again.")) {
        repo.forget(id = fact.id)
        facts = facts.filter { it.id != fact.id }
    }

    suspend fun forgetAll() = act(localized("Couldn't forget everything. Please try again.")) {
        repo.forgetAll()
        facts = emptyList()
    }

    private suspend fun act(fallback: String, action: suspend () -> Unit) {
        error = null
        try {
            action()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (failure is HLError.AiUnavailable) {
                isCoachDisabled = true
                facts = emptyList()
            } else {
                error = (failure as? HLError)?.userFacingDescription ?: fallback
            }
        }
    }

    fun clearError() {
        error = null
    }

    override fun clearOnLogout() {
        facts = emptyList()
        isLoading = false
        error = null
        isCoachDisabled = false
        didLoad = false
    }
}

package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.repositories.CoachCadenceSuggestionsRepository
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.tryOrNull

object CoachCadenceSuggestionsDefaultsKeys {
    /** The older switch of this phone. On where nobody touched it. */
    const val enabled = "hl.coach.cadenceSuggestions.enabled"
    const val dismissed = "hl.coach.cadenceSuggestions.dismissed"

    /** What the account says. It wins once it is known. */
    const val serverMirrorEnabled = "hl.settings.coach.reminderSuggestions.enabled"
}

/** What the coach proposed to measure regularly. Nothing is made without a yes, and a no stays a no. */
class CoachCadenceSuggestionsStore(
    private val repo: CoachCadenceSuggestionsRepository,
    /** Reads the reminders again: the server has just made one. */
    private val reloadReminders: suspend () -> Unit = {},
    private val defaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    var suggestions: List<CoachCadenceSuggestion> by mutableStateOf(emptyList())
        private set
    private var dismissedIDs: Set<String> = defaults.stringArray(forKey = CoachCadenceSuggestionsDefaultsKeys.dismissed).orEmpty().toSet()

    /** One card for one proposal. */
    fun present(suggestion: CoachCadenceSuggestion) {
        if (!enabledOptIn() || suggestion.cadenceId in dismissedIDs) return
        suggestions = suggestions.filter { it.cadenceId != suggestion.cadenceId } + suggestion
    }

    private fun enabledOptIn(): Boolean =
        listOf(CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled, CoachCadenceSuggestionsDefaultsKeys.enabled)
            .firstOrNull { defaults.contains(it) }
            ?.let { defaults.bool(forKey = it) } ?: true

    /** The card comes back when it failed. */
    suspend fun accept(suggestion: CoachCadenceSuggestion): Boolean {
        val snapshot = suggestions
        suggestions = suggestions.filter { it.id != suggestion.id }
        if (!act(suggestion, CoachCadenceSuggestionsRepository.Action.accept)) {
            suggestions = snapshot
            return false
        }
        reloadReminders()
        return true
    }

    /** It stays away also when the server did not hear it. */
    suspend fun dismiss(suggestion: CoachCadenceSuggestion): Boolean {
        suggestions = suggestions.filter { it.id != suggestion.id }
        dismissedIDs = dismissedIDs + suggestion.cadenceId
        defaults.set(dismissedIDs.toList(), forKey = CoachCadenceSuggestionsDefaultsKeys.dismissed)
        return act(suggestion, CoachCadenceSuggestionsRepository.Action.dismiss)
    }

    private suspend fun act(suggestion: CoachCadenceSuggestion, action: CoachCadenceSuggestionsRepository.Action): Boolean =
        tryOrNull { repo.act(cadenceId = suggestion.cadenceId, action = action) } != null

    /** The answers stay: they are about the phone. */
    override fun clearOnLogout() {
        suggestions = emptyList()
    }
}

// omitted: focusFilterConfig: Android has no focus filter of an app
// omitted: seedForTesting: tests use `present`

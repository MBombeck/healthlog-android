package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CoachDefaultWindow
import dev.healthlog.android.models.InsightsPrivacyMode
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.repositories.fetchCoachDefaultWindow
import dev.healthlog.android.repositories.setCoachDefaultWindow
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.resultOf
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** The settings page of the coach. The values belong to the server: a switch moves at once and goes back when the server refuses, or when nobody waits for its answer any more; after a sign-out nothing goes back. */
class AICoachSettingsStore(
    private val repo: AICoachSettingsRepository,
    private val defaults: UserDefaults = UserDefaults.standard,
    /** Without it the pages of the coach come and go with the next look at the account. */
    private val moduleGate: ModuleGate? = null,
) : LogoutClearable {
    var documentsAutoAiRead by mutableStateOf(false)
        private set
    var insightsPrivacyMode: InsightsPrivacyMode by mutableStateOf(InsightsPrivacyMode.aggregated)
        private set

    /** Null until the server has said it. The switch is hidden until then, so a guess of this phone is never written up. */
    var coachDisabled: Boolean? by mutableStateOf(null)
        private set

    /** Null until the server has said it. */
    var reminderSuggestionsEnabled: Boolean? by mutableStateOf(null)
        private set
    var didLoad by mutableStateOf(false)
        private set
    var isDocumentsWriteInFlight by mutableStateOf(false)
        private set
    var isInsightsWriteInFlight by mutableStateOf(false)
        private set
    var isCoachWriteInFlight by mutableStateOf(false)
        private set
    var isReminderWriteInFlight by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** Null until loaded, or for a word this app does not know. */
    var coachDefaultWindow: CoachDefaultWindow? by mutableStateOf(null)
        private set
    var isWindowWriteInFlight by mutableStateOf(false)
        private set

    suspend fun loadCoachDefaultWindow() {
        tryOrNull { repo.fetchCoachDefaultWindow() }?.let { coachDefaultWindow = it }
    }

    suspend fun setCoachDefaultWindow(window: CoachDefaultWindow) {
        if (coachDefaultWindow == window) return
        val previous = coachDefaultWindow
        coachDefaultWindow = window
        isWindowWriteInFlight = true
        try {
            coachDefaultWindow = repo.setCoachDefaultWindow(window) ?: window
            error = null
        } catch (cancellation: CancellationException) {
            if (isWindowWriteInFlight) coachDefaultWindow = previous
            throw cancellation
        } catch (failure: Exception) {
            coachDefaultWindow = previous
            error = failure.asHLError()
        } finally {
            isWindowWriteInFlight = false
        }
    }

    /** Each one counts for itself: an older server without one of the routes leaves the others. Nothing is ever written here. */
    suspend fun load() = coroutineScope {
        error = null
        val docs = async { resultOf { repo.fetchDocumentsAutoAiRead() } }
        val insights = async { resultOf { repo.fetchInsightsPrivacyMode() } }
        val disable = async { resultOf { repo.fetchDisableCoach() } }
        val reminder = async { resultOf { fetchReminderSuggestionsEnabled() } }
        docs.await().onSuccess { documentsAutoAiRead = it }.onFailure { error = (it as Exception).asHLError() }
        insights.await().onSuccess { insightsPrivacyMode = it }.onFailure { error = (it as Exception).asHLError() }
        disable.await().onSuccess {
            coachDisabled = it
            defaults.set(it, forKey = Keys.coachDisabled)
        }
        reminder.await().onSuccess {
            reminderSuggestionsEnabled = it
            defaults.set(it, forKey = CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled)
        }
        didLoad = true
    }

    /** On unless the account says otherwise, as on the server. */
    private suspend fun fetchReminderSuggestionsEnabled(): Boolean = reminderEnabled(repo.fetchCoachPrefsRaw()) ?: true

    private fun reminderEnabled(raw: JsonObject): Boolean? =
        ((raw["reminderSuggestions"] as? JsonObject)?.get("enabled") as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    /** The one place that writes it, and only after a tap. */
    suspend fun setCoachDisabled(disabled: Boolean) {
        if (coachDisabled == disabled) return
        val previous = coachDisabled
        mirrorCoachDisabled(disabled)
        isCoachWriteInFlight = true
        error = null
        try {
            val echoed = repo.setDisableCoach(disabled)
            mirrorCoachDisabled(echoed)
            moduleGate?.applyModuleOptimistic(wireKey = ModuleKey.coach.wireKey, enabled = !echoed)
        } catch (cancellation: CancellationException) {
            if (isCoachWriteInFlight) revertCoachDisabled(to = previous)
            throw cancellation
        } catch (failure: Exception) {
            revertCoachDisabled(to = previous)
            error = failure.asHLError()
        } finally {
            isCoachWriteInFlight = false
        }
    }

    private fun mirrorCoachDisabled(value: Boolean?) {
        coachDisabled = value
        defaults.set(value, forKey = Keys.coachDisabled)
    }

    private fun revertCoachDisabled(to: Boolean?) = mirrorCoachDisabled(to)

    suspend fun setReminderSuggestionsEnabled(enabled: Boolean) {
        if (reminderSuggestionsEnabled == enabled) return
        val previous = reminderSuggestionsEnabled
        mirrorReminder(enabled)
        isReminderWriteInFlight = true
        error = null
        try {
            reminderEnabled(repo.setReminderSuggestionsEnabled(enabled))?.let(::mirrorReminder)
        } catch (cancellation: CancellationException) {
            if (isReminderWriteInFlight) revertReminder(to = previous)
            throw cancellation
        } catch (failure: Exception) {
            revertReminder(to = previous)
            error = failure.asHLError()
        } finally {
            isReminderWriteInFlight = false
        }
    }

    private fun mirrorReminder(value: Boolean?) {
        reminderSuggestionsEnabled = value
        defaults.set(value, forKey = CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled)
    }

    private fun revertReminder(to: Boolean?) = mirrorReminder(to)

    suspend fun setDocumentsAutoAiRead(enabled: Boolean) {
        if (documentsAutoAiRead == enabled) return
        val previous = documentsAutoAiRead
        documentsAutoAiRead = enabled
        isDocumentsWriteInFlight = true
        error = null
        try {
            documentsAutoAiRead = repo.setDocumentsAutoAiRead(enabled)
        } catch (cancellation: CancellationException) {
            if (isDocumentsWriteInFlight) documentsAutoAiRead = previous
            throw cancellation
        } catch (failure: Exception) {
            documentsAutoAiRead = previous
            error = failure.asHLError()
        } finally {
            isDocumentsWriteInFlight = false
        }
    }

    suspend fun setInsightsPrivacyMode(mode: InsightsPrivacyMode) {
        if (insightsPrivacyMode == mode) return
        val previous = insightsPrivacyMode
        insightsPrivacyMode = mode
        isInsightsWriteInFlight = true
        error = null
        try {
            repo.setInsightsPrivacyMode(mode)
        } catch (cancellation: CancellationException) {
            if (isInsightsWriteInFlight) insightsPrivacyMode = previous
            throw cancellation
        } catch (failure: Exception) {
            insightsPrivacyMode = previous
            error = failure.asHLError()
        } finally {
            isInsightsWriteInFlight = false
        }
    }

    override fun clearOnLogout() {
        documentsAutoAiRead = false
        insightsPrivacyMode = InsightsPrivacyMode.aggregated
        didLoad = false
        isDocumentsWriteInFlight = false
        isInsightsWriteInFlight = false
        error = null
        coachDisabled = null
        reminderSuggestionsEnabled = null
        isCoachWriteInFlight = false
        isReminderWriteInFlight = false
        // iOS keeps the window for the next account.
        coachDefaultWindow = null
        isWindowWriteInFlight = false
        defaults.removeObject(forKey = Keys.coachDisabled)
        defaults.removeObject(forKey = CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled)
    }

    private object Keys {
        const val coachDisabled = "hl.settings.coach.disabled"
    }
}

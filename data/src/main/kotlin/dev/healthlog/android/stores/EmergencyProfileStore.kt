package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.records.EmergencyProfile
import dev.healthlog.android.models.records.EmergencyProfileDraft
import dev.healthlog.android.repositories.EmergencyProfileRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** The emergency profile of the record on screen. Made by its card and gone with it, so no answer survives a change of the person. */
class EmergencyProfileStore(private val repository: EmergencyProfileRepository) {
    sealed interface State {
        data object Loading : State

        /** The server has no profile for this person: no card. */
        data object Unavailable : State
        data object Failed : State
        data class Loaded(val profile: EmergencyProfile) : State
    }

    var state: State by mutableStateOf(State.Loading)
        private set

    /** What the sheet says after a refused save. */
    var saveError: String? by mutableStateOf(null)
        private set

    val profile: EmergencyProfile?
        get() = (state as? State.Loaded)?.profile

    /** A failed read keeps what is already shown. */
    suspend fun load() {
        try {
            state = State.Loaded(repository.profile())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (EmergencyProfileRepository.isUnavailable(error)) {
                state = State.Unavailable
            } else if (profile == null && error !is HLError.Canceled) {
                state = State.Failed
            }
        }
    }

    /** True when the sheet may close. */
    suspend fun save(draft: EmergencyProfileDraft): Boolean {
        val profile = profile ?: return false
        saveError = null
        val patch = draft.patch(from = profile)
        if (patch.isEmpty) return true
        try {
            state = State.Loaded(repository.update(patch))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            saveError = (error as? HLError)?.userFacingDescription?.ifEmpty { null } ?: localized("emergencyProfile.saveError")
            return false
        }
        return true
    }

    fun clearSaveError() {
        saveError = null
    }
}

// omitted: onChanged: tells the emergency card in Apple Wallet to read again; there is no Wallet here

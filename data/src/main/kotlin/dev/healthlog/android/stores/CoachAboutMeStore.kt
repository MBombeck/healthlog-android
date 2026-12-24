package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CoachAboutMeConflict
import dev.healthlog.android.models.CoachAboutMeDTO
import dev.healthlog.android.models.CoachAboutMeFieldChanges
import dev.healthlog.android.models.CoachAboutMeWrite
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.coroutines.CancellationException

/** What a person tells the coach about themselves, as it stands in the form. Read anew each time, never kept. */
class CoachAboutMeStore(private val repository: CoachAboutMeRepository) : LogoutClearable {
    var aboutMe by mutableStateOf("")
    var conditions by mutableStateOf("")
    var allergies by mutableStateOf("")
    var coachFocus by mutableStateOf("")

    var pendingQuestions by mutableStateOf(emptyList<String>())
        private set

    /** The bounds of the server. */
    var maxChars by mutableIntStateOf(4000)
        private set
    var fieldMaxChars by mutableIntStateOf(500)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set

    /** The first read succeeded, so an empty field is empty. */
    var didLoad by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    enum class SaveOutcome {
        idle,
        saved,
        failed,

        /** Changed elsewhere meanwhile. What is there now is loaded, the person's own changes stay in the form. */
        conflict,
    }

    var saveOutcome by mutableStateOf(SaveOutcome.idle)
        private set
    private var lastServerState: CoachAboutMeWrite? by mutableStateOf(null)

    val hasChanges: Boolean
        get() = lastServerState?.let { currentWrite() != it } ?: false

    suspend fun load() {
        isLoading = true
        loadFailed = false
        try {
            apply(repository.get())
            didLoad = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.error("CoachAboutMe load failed: ${error.javaClass.simpleName}")
            loadFailed = true
        } finally {
            isLoading = false
        }
    }

    suspend fun save() {
        if (isSaving) return
        isSaving = true
        val draft = currentWrite()
        val changes = CoachAboutMeFieldChanges(from = lastServerState ?: CoachAboutMeWrite("", "", "", ""), to = draft)
        try {
            if (!changes.isEmpty) apply(repository.save(changes))
            saveOutcome = SaveOutcome.saved
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (conflict: CoachAboutMeConflict) {
            apply(conflict.fresh)
            if (changes.aboutMe != null) aboutMe = draft.aboutMe
            if (changes.conditions != null) conditions = draft.conditions
            if (changes.allergies != null) allergies = draft.allergies
            if (changes.coachFocus != null) coachFocus = draft.coachFocus
            saveOutcome = SaveOutcome.conflict
        } catch (error: Exception) {
            HLLog.api.error("CoachAboutMe save failed: ${error.javaClass.simpleName}")
            saveOutcome = SaveOutcome.failed
        } finally {
            isSaving = false
        }
    }

    fun clearSaveOutcome() {
        saveOutcome = SaveOutcome.idle
    }

    override fun clearOnLogout() {
        aboutMe = ""
        conditions = ""
        allergies = ""
        coachFocus = ""
        pendingQuestions = emptyList()
        saveOutcome = SaveOutcome.idle
        lastServerState = null
        isLoading = false
        isSaving = false
        loadFailed = false
        didLoad = false
    }

    private fun currentWrite() = CoachAboutMeWrite(
        aboutMe = aboutMe.trimmingWhitespacesAndNewlines(),
        conditions = conditions.trimmingWhitespacesAndNewlines(),
        allergies = allergies.trimmingWhitespacesAndNewlines(),
        coachFocus = coachFocus.trimmingWhitespacesAndNewlines(),
    )

    private fun apply(dto: CoachAboutMeDTO) {
        aboutMe = dto.aboutMe.orEmpty()
        conditions = dto.conditions.orEmpty()
        allergies = dto.allergies.orEmpty()
        coachFocus = dto.coachFocus.orEmpty()
        pendingQuestions = dto.pendingQuestions
        maxChars = dto.maxChars
        fieldMaxChars = dto.fieldMaxChars
        lastServerState = currentWrite()
    }
}

// omitted: adopted, dismissed, inFlightQuestions, QuestionActionOutcome, questionOutcome, adoptQuestion, dismissQuestion, remember, refreshAfterAction: the questions of the coach, with its page
// omitted: clearPHIOnLogout: clearOnLogout is the one way
// omitted: seedLoadedStateForTesting: the tests answer the request

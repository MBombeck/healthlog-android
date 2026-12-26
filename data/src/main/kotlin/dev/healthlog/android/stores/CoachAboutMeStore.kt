package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CoachAboutMeAdoptResult
import dev.healthlog.android.models.CoachAboutMeAdoptWrite
import dev.healthlog.android.models.CoachAboutMeConflict
import dev.healthlog.android.models.CoachAboutMeDTO
import dev.healthlog.android.models.CoachAboutMeDismissWrite
import dev.healthlog.android.models.CoachAboutMeFieldChanges
import dev.healthlog.android.models.CoachAboutMeWrite
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.repositories.isWaitingInQueue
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

    /** Questions whose answer is on its way. */
    var inFlightQuestions by mutableStateOf(emptySet<String>())
        private set

    enum class QuestionActionOutcome { idle, adopted, dismissed, failed }

    var questionOutcome by mutableStateOf(QuestionActionOutcome.idle)
        private set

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

    /** The answer joins the field it belongs to, which the server finds. The question goes at once and comes back only when the server refuses. */
    suspend fun adoptQuestion(question: String, answer: String) {
        val said = answer.trimmingWhitespacesAndNewlines()
        if (said.isEmpty()) return
        settleQuestion(question, QuestionActionOutcome.adopted) {
            repository.adopt(CoachAboutMeAdoptWrite(question = question, answer = said))
            // The answer to it names the field, not what stands in it now.
            refreshAfterAction()
        }
    }

    suspend fun dismissQuestion(question: String) = settleQuestion(question, QuestionActionOutcome.dismissed) {
        pendingQuestions = repository.dismissQuestion(CoachAboutMeDismissWrite(question = question)).questions
    }

    private suspend fun settleQuestion(question: String, done: QuestionActionOutcome, write: suspend () -> Unit) {
        if (question in inFlightQuestions) return
        inFlightQuestions += question
        questionOutcome = QuestionActionOutcome.idle
        val before = pendingQuestions
        pendingQuestions = before - question
        try {
            write()
            questionOutcome = done
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // Waiting in the queue it is answered: asked again, the same answer would go out twice.
            if (error.isWaitingInQueue) {
                questionOutcome = done
            } else {
                HLLog.api.error("CoachAboutMe question failed: ${error.javaClass.simpleName}")
                pendingQuestions = before
                questionOutcome = QuestionActionOutcome.failed
            }
        } finally {
            inFlightQuestions -= question
        }
    }

    /** "Remember this": a sentence of the person from the chat. Null when it did not reach the server; without a network it still waits in the queue. */
    suspend fun remember(statement: String): CoachAboutMeAdoptResult? {
        val said = statement.trimmingWhitespacesAndNewlines()
        if (said.isEmpty()) return null
        return try {
            repository.adopt(CoachAboutMeAdoptWrite(question = null, answer = said)).also { if (didLoad && !hasChanges) refreshAfterAction() }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.error("CoachAboutMe remember failed: ${error.javaClass.simpleName}")
            null
        }
    }

    /** The write landed; a page that cannot be read again keeps what it shows. */
    private suspend fun refreshAfterAction() {
        try {
            apply(repository.get())
            didLoad = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.error("CoachAboutMe post-action refresh failed: ${error.javaClass.simpleName}")
        }
    }

    override fun clearOnLogout() {
        aboutMe = ""
        conditions = ""
        allergies = ""
        coachFocus = ""
        pendingQuestions = emptyList()
        inFlightQuestions = emptySet()
        questionOutcome = QuestionActionOutcome.idle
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

// inlined: adopted, dismissed: QuestionActionOutcome. The field an answer joined is never shown
// omitted: clearPHIOnLogout: clearOnLogout is the one way
// omitted: seedLoadedStateForTesting: the tests answer the request

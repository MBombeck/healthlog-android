package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.documents.DocumentChatError
import dev.healthlog.android.models.documents.DocumentChatMessageRole
import dev.healthlog.android.models.documents.DocumentChatStreamToken
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.chatHistory
import dev.healthlog.android.repositories.chatStream
import dev.healthlog.android.repositories.mapStreamOpenError
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The conversation about one document. There is one per document: the newest is
 * taken up again, and the first question opens one. Belongs to its sheet.
 */
class DocumentChatStore(internal val repository: DocumentsRepository, internal val documentId: String) : LogoutClearable {
    data class Turn(val id: String, val role: DocumentChatMessageRole, val text: String)

    enum class ErrorState {
        notIndexed,
        consentRequired,

        /** The operator switched it off. */
        operatorDisabled,
        recordNotPermitted,
        noProvider,
        limitReached,
        generic,
        ;

        /** Nothing typed here can change it, so there is no field to type in. */
        val isDeadEnd: Boolean
            get() = when (this) {
                notIndexed, consentRequired, operatorDisabled, recordNotPermitted, noProvider -> true
                limitReached, generic -> false
            }

        companion object {
            fun of(error: DocumentChatError): ErrorState = when (error) {
                is DocumentChatError.NotIndexed -> notIndexed
                is DocumentChatError.ConsentRequired -> consentRequired
                is DocumentChatError.OperatorDisabled -> operatorDisabled
                is DocumentChatError.RecordNotPermitted -> recordNotPermitted
                is DocumentChatError.NoProvider -> noProvider
                is DocumentChatError.LimitReached -> limitReached
                is DocumentChatError.Provider, is DocumentChatError.EmptyReply, is DocumentChatError.Decode -> generic
            }
        }
    }

    /** What stands in the field and was not sent. Here and not in the page: a turned phone draws the sheet anew. */
    var draft by mutableStateOf("")
    var messages: List<Turn> by mutableStateOf(emptyList())
        internal set

    /** The answer as far as it has come. */
    var streamingText by mutableStateOf("")
        internal set
    var isResponding by mutableStateOf(false)
        internal set
    var isLoadingHistory by mutableStateOf(false)
        internal set
    var didLoadHistory by mutableStateOf(false)
        internal set
    var errorState: ErrorState? by mutableStateOf(null)
        internal set
    var conversationId: String? by mutableStateOf(null)
        internal set
    private var turnTask: Job? = null

    val isEmpty: Boolean
        get() = messages.isEmpty() && streamingText.isEmpty() && !isResponding

    /**
     * Once. A failure says nothing: the sheet is empty and can be used. The read
     * runs in a task of its own: the page that asked for it may be drawn anew,
     * and the next one waits for the same read.
     */
    suspend fun loadHistory() {
        val task = historyTask ?: Task { readHistory() }.also { historyTask = it }
        task.join()
    }

    private var historyTask: Job? = null

    private suspend fun readHistory() {
        isLoadingHistory = true
        try {
            val newest = repository.chatHistory(id = documentId).conversations.firstOrNull() ?: return
            val thread = repository.chatHistory(id = documentId, conversationId = newest.id).detail ?: return
            // Whoever was faster than the read keeps what stands there. An answer the server does not store, as the help in a crisis, would be gone.
            if (messages.isNotEmpty()) return
            conversationId = thread.id
            messages = thread.messages.map { Turn(id = it.id, role = it.role, text = it.content) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Nobody ever asked about this document, or the history cannot be read right now.
        } finally {
            isLoadingHistory = false
            didLoadHistory = true
        }
    }

    suspend fun send(raw: String) {
        val trimmed = raw.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty() || isResponding) return
        messages = messages + Turn(id = newID(), role = DocumentChatMessageRole.user, text = trimmed)
        runTurn(message = trimmed)
    }

    /** The same question again, without writing it a second time. */
    suspend fun retry() {
        if (isResponding) return
        val last = messages.lastOrNull { it.role == DocumentChatMessageRole.user } ?: return
        runTurn(message = last.text)
    }

    /** Ends the connection. What had come of the answer goes. */
    fun cancel() {
        turnTask?.cancel()
    }

    private suspend fun runTurn(message: String) {
        errorState = null
        streamingText = ""
        isResponding = true
        try {
            val task = Task { drive(message) }
            turnTask = task
            // As `task.value`: the turn goes on without whoever asked, and until it ends [cancel] has to reach it.
            withContext(NonCancellable) { task.join() }
        } finally {
            isResponding = false
            turnTask = null
        }
    }

    private suspend fun drive(message: String) {
        var latestMessageId: String? = null
        try {
            repository.chatStream(id = documentId, message = message, conversationId = conversationId, locale = localeCode).collect { token ->
                when (token) {
                    is DocumentChatStreamToken.Token -> streamingText += token.text
                    is DocumentChatStreamToken.Done -> {
                        if (!token.conversationId.isNullOrEmpty()) conversationId = token.conversationId
                        latestMessageId = token.messageId
                    }
                }
            }
            finaliseAssistantTurn(messageId = latestMessageId)
        } catch (cancellation: CancellationException) {
            streamingText = ""
            throw cancellation
        } catch (error: Exception) {
            streamingText = ""
            applyStreamError(error)
        }
    }

    private fun finaliseAssistantTurn(messageId: String?) {
        val text = streamingText.trimmingWhitespacesAndNewlines()
        streamingText = ""
        if (text.isEmpty()) {
            errorState = ErrorState.generic
            return
        }
        messages = messages + Turn(id = messageId ?: newID(), role = DocumentChatMessageRole.assistant, text = text)
    }

    private fun applyStreamError(error: Exception) {
        val typed = error as? DocumentChatError ?: DocumentsRepository.mapStreamOpenError(error) as? DocumentChatError
        errorState = typed?.let { ErrorState.of(it) } ?: ErrorState.generic
    }

    private fun newID(): String = UUID.randomUUID().toString().uppercase(Locale.ROOT)

    override fun clearOnLogout() {
        cancel()
        turnTask = null
        historyTask?.cancel()
        historyTask = null
        draft = ""
        messages = emptyList()
        streamingText = ""
        isResponding = false
        isLoadingHistory = false
        didLoadHistory = false
        errorState = null
        conversationId = null
    }

    companion object {
        /** In which language a refusal is written. */
        internal val localeCode: String?
            get() = AppLanguage.current.chatServerCode()
    }
}

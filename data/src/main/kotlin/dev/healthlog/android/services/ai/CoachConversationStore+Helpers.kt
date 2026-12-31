package dev.healthlog.android.services.ai

import dev.healthlog.android.models.CoachChatRole
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What has arrived of an answer, and whether it stands on the page. */
internal class ServerStreamRender {
    var text = ""
        private set
    var didAppend = false
        private set

    /** The filter found something: nothing more of this answer is shown while it arrives. */
    var isHeld = false
        private set

    fun append(token: String) {
        text += token
    }

    fun markAppended() {
        didAppend = true
    }

    fun hold() {
        isHeld = true
    }
}

/** Reading a long answer against every row takes a while, so not where the page is drawn. */
internal suspend fun containsForbiddenPattern(`in`: String): Boolean = withContext(Dispatchers.Default) { MDRSafetyFilter.containsForbiddenPattern(`in`) }

/** What the model wrote, or the neutral sentence in its place. That one names no number, so the card stands below it when the answer named an emergency. */
internal suspend fun CoachConversationStore.filteredReply(text: String): String {
    if (!containsForbiddenPattern(text)) return text
    CrisisGateNotice.forWithheldAnswer(text)?.let { crisisNotice = it }
    return localized("coach.filtered.refusal")
}

/** In the profile of a child this phone keeps what the server keeps, and no more. Null: nothing of the turn. [model] is what the filter left of the model's part. */
internal fun keptReply(reply: CoachServerService.Reply, model: String?): String? = when {
    reply.messageId == null -> null
    reply.fixedIsUnsaved -> model
    else -> shownReply(reply, model)
}

/** The filter judges the model alone: the numbers that help stand under a refused answer too. */
internal fun shownReply(reply: CoachServerService.Reply, model: String?): String = listOfNotNull(model, reply.fixedText).joinToString("\n\n")

internal fun CoachConversationStore.upsertStreamingAssistant(text: String, isFirstPartial: Boolean) {
    val last = chat.lastOrNull()
    chat = if (isFirstPartial || last?.role != CoachChatRole.assistant) {
        chat + CoachChatEntry(role = CoachChatRole.assistant, content = text)
    } else {
        // The same bubble while it grows, so a list does not jump.
        chat.dropLast(1) + last.copy(content = text)
    }
}

/** Half an answer is none. */
internal fun CoachConversationStore.dropPartialAnswer(render: ServerStreamRender) {
    if (render.didAppend && chat.lastOrNull()?.role == CoachChatRole.assistant) chat = chat.dropLast(1)
}

/** Said here instead of being sent and refused. */
internal fun CoachConversationStore.refusesOverlongServerMessage(text: String): Boolean {
    if (text.length <= CoachConversationStore.serverMessageLimit) return false
    lastError = CoachServerError.Provider(CoachConversationStore.messageTooLongCode)
    return true
}

/** A conversation deleted elsewhere ends here too: the next turn begins a new one. */
internal fun CoachConversationStore.noteServerTurnFailure(error: Exception, prior: String?) {
    if (prior != null && error is HLError.Server && error.status == 404 && error.code == CoachConversationStore.conversationGoneCode) {
        serverConversationID = null
        rememberConversationID(null)
        lastError = CoachServerError.Provider(CoachConversationStore.conversationGoneCode)
    } else {
        lastError = error
    }
}

// inlined: safeReplyText: filteredReply
// inlined: serverLocaleCode: respondOnServer
// inlined: appendUser, appendAssistant, lastEntityID, hydrate, persistMessage, bridgeCadenceSuggestion, serverMessageLimit, messageTooLongCode, conversationGoneCode, conversationIDKey, rememberConversationID: CoachConversationStore
// inlined: isFirstPartial: `!didAppend`
// omitted: composePrompt, dropStreamingAssistant, emptyGenerationOutcome: the model on the phone

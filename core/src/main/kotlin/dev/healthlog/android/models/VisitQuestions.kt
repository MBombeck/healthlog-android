package dev.healthlog.android.models

import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/**
 * **Questions for a visit**, prepared ahead of the server.
 *
 * The server has no such field yet, and what it takes for a visit refuses keys
 * it does not know. So everything the app assumes stands in this file alone: the
 * key, the name of the field, the shape of one question and that a write
 * replaces the whole list in order. Until a server lists [featureKey] the card
 * is not shown and nothing is sent.
 */
object VisitQuestionsContract {
    /** A proposal, not agreed with the server yet. */
    val featureKey = ServerFeatureKey.encounterQuestions

    /** The name of the list on a visit, read and written. */
    const val field = "questions"

    /** At most this many questions, and this long each, as the reason. */
    const val limit = 50
    const val textLimit = 500

    fun isOpen(defaults: UserDefaults = UserDefaults.standard): Boolean = ServerFeatureKeys.isOpen(featureKey, defaults = defaults)
}

/** One question the person wants to ask. Written by the person, never by the app. */
@Serializable
data class VisitQuestion(val text: String, val done: Boolean = false)

/** `questions` on a visit: the whole list in its order. */
@Serializable
data class VisitQuestionsWire(val questions: List<VisitQuestion>? = null)

/** The edits of the list, apart from the view. */
object VisitQuestionList {
    /** [to] with [text] at its end; unchanged for a blank text or a full list. */
    fun adding(text: String, to: List<VisitQuestion>): List<VisitQuestion> {
        val trimmed = text.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty() || to.size >= VisitQuestionsContract.limit) return to
        return to + VisitQuestion(text = trimmed.prefixCharacters(VisitQuestionsContract.textLimit))
    }

    fun toggling(index: Int, `in`: List<VisitQuestion>): List<VisitQuestion> =
        `in`.mapIndexed { at, question -> if (at == index) question.copy(done = !question.done) else question }

    fun removing(index: Int, from: List<VisitQuestion>): List<VisitQuestion> = from.filterIndexed { at, _ -> at != index }
}

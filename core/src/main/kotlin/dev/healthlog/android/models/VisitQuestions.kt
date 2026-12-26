package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.limited
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/**
 * **Questions for a visit** (server 1.51.0).
 *
 * Every edit goes out on its own and is answered with the whole list, so two
 * devices never overwrite each other's lines. The app never sends the list as a
 * whole and needs no `questionsRevision`, which a `PATCH` of the visit must
 * bring along with `questions`. Without the key the card is not shown and
 * nothing is sent; what waits in the outbox stays there
 * (`OutboxQueue.Operation.requiredFeature`).
 */
object VisitQuestionsContract {
    val featureKey = ServerFeatureKey.encounterQuestions

    /** The name of the list on a visit. */
    const val field = "questions"

    /** At most this many questions, and this many UTF-16 units each. */
    const val limit = 50
    const val textLimit = 500

    /** The report entry that prints a visit's open questions. */
    const val reportLeaf = "VISIT_QUESTIONS"

    fun isOpen(defaults: UserDefaults = UserDefaults.standard): Boolean = ServerFeatureKeys.isOpen(featureKey, defaults = defaults)

    /** Questions can change while the visit is booked; afterwards the server keeps the list as it was. */
    fun isWritable(status: String?): Boolean = status == "PLANNED"

    /**
     * [text] as the server takes it: without the space around it, cut at a whole
     * character. Null for a blank. The field takes no more than that, so nothing
     * typed is cut here unseen.
     */
    fun trimmed(text: String): String? =
        text.trimmingWhitespacesAndNewlines().limited(toUTF16 = textLimit).trimmingWhitespacesAndNewlines().ifEmpty { null }
}

/** One question the person wants to ask. Written by the person, never by the app. [id] comes from the server; a question on its way there has none. */
@Serializable
data class VisitQuestion(val id: String? = null, val text: String, val done: Boolean = false)

/** The answer to a write of one question: the list as it stands now. */
@Serializable
data class VisitQuestionsAnswer(val questions: List<VisitQuestion>)

/** One edit of the list and the request it is. */
sealed interface VisitQuestionEdit {
    /** [index] puts a removed question back where it stood; null is the end. */
    data class Add(val text: String, val done: Boolean? = null, val index: Int? = null) : VisitQuestionEdit
    data class Tick(val id: String, val done: Boolean) : VisitQuestionEdit
    data class Remove(val id: String) : VisitQuestionEdit

    /** The body of `POST` and of `PATCH`; `DELETE` has none. A field without a value is left out. */
    @Serializable
    data class Body(val text: String? = null, val done: Boolean? = null, val index: Int? = null)

    val body: Body?
        get() = when (this) {
            is Add -> Body(text = text, done = done, index = index)
            is Tick -> Body(done = done)
            is Remove -> null
        }

    /** The list as it reads once the server has taken this edit. */
    fun applied(to: List<VisitQuestion>): List<VisitQuestion> = when (this) {
        is Add -> to.toMutableList().apply { add(minOf(index ?: size, size), VisitQuestion(text = text, done = done ?: false)) }
        is Tick -> to.map { if (it.id == id) it.copy(done = done) else it }
        is Remove -> to.filter { it.id != id }
    }
}

/** How the server refused a write of a question. */
enum class VisitQuestionRefusal {
    /** The visit is no longer booked. */
    locked,

    /** The question was deleted on another device. */
    gone,

    /** The list holds 50 already. */
    full,
    ;

    companion object {
        fun of(error: Throwable): VisitQuestionRefusal? = when ((error as? HLError.Server)?.code) {
            "encounter.questions-locked" -> locked
            "encounter.question-not-found" -> gone
            "encounter.questions-limit" -> full
            else -> null
        }
    }
}

// inlined: VisitQuestionsWire: the field `questions` of Visit

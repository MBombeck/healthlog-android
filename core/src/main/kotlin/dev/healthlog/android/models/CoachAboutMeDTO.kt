package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** `/api/coach/about-me`: what a person tells the coach about themselves. */
@Serializable
data class CoachAboutMeDTO(
    val aboutMe: String? = null,
    val conditions: String? = null,
    val allergies: String? = null,
    val coachFocus: String? = null,
    /** What the coach would like to know, three at most. */
    val pendingQuestions: List<String>,
    val updatedAt: String? = null,
    val maxChars: Int,
    val fieldMaxChars: Int,
)

/** All four fields as they stand in the form. An empty text clears one. */
@Serializable
data class CoachAboutMeWrite(val aboutMe: String, val conditions: String, val allergies: String, val coachFocus: String)

/** Only what the person changed: the server leaves the others as they are, also when they were changed on the web meanwhile. */
@Serializable
data class CoachAboutMeFieldChanges(
    val aboutMe: String? = null,
    val conditions: String? = null,
    val allergies: String? = null,
    val coachFocus: String? = null,
) {
    constructor(from: CoachAboutMeWrite, to: CoachAboutMeWrite) : this(
        aboutMe = to.aboutMe.takeIf { it != from.aboutMe },
        conditions = to.conditions.takeIf { it != from.conditions },
        allergies = to.allergies.takeIf { it != from.allergies },
        coachFocus = to.coachFocus.takeIf { it != from.coachFocus },
    )

    val isEmpty: Boolean
        get() = aboutMe == null && conditions == null && allergies == null && coachFocus == null
}

/** Somebody else was faster and nothing was written. [fresh] is what stands there now. */
class CoachAboutMeConflict(val fresh: CoachAboutMeDTO) : Exception()

/** An answer to a question of the coach, or a sentence to remember, which has no [question]. */
@Serializable
data class CoachAboutMeAdoptWrite(val question: String? = null, val answer: String)

/** [adopted] is false for something that is there already. */
@Serializable
data class CoachAboutMeAdoptResult(val adopted: Boolean, val field: String? = null, val reason: String? = null)

/** Without a [question] all of them go. */
@Serializable
data class CoachAboutMeDismissWrite(val question: String? = null)

@Serializable
data class CoachAboutMeQuestionsResult(val questions: List<String>)

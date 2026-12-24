package dev.healthlog.android.screens.mood

import dev.healthlog.android.util.localized

/** The words and the pictures of the five levels, the same everywhere. */
object MoodCopy {
    /** A level this build cannot name is no sixth step of the scale. */
    fun levelLabel(score: Int?): String = if (score == null) localized("mood.level.unknown") else scoreLabel(score)

    fun scoreLabel(score: Int): String = when (score.coerceIn(1, 5)) {
        1 -> localized("Awful")
        2 -> localized("Bad")
        3 -> localized("mood.score.ok")
        4 -> localized("Good")
        else -> localized("Great")
    }

    /** One of the five pictures `Mood1` to `Mood5`. */
    fun iconName(`for`: Int): String = "Mood${`for`.coerceIn(1, 5)}"

    /** Says where on the scale it is, not only the word. */
    fun accessibilityLabel(`for`: Int): String = when (`for`.coerceIn(1, 5)) {
        1 -> localized("Very bad")
        2 -> localized("Bad")
        3 -> localized("Neutral")
        4 -> localized("Good")
        else -> localized("Very good")
    }
}

package dev.healthlog.android.screens.medications

import java.text.BreakIterator

/**
 * When the editor sends the note of a medication: only when the person changed
 * it, so a note written elsewhere is never overwritten by an edit of the time.
 * An emptied note goes out as "", which clears it.
 */
object MedicationNoteWrite {
    /** `MEDICATION_NOTE_MAX_CHARS` of the server. */
    const val maxCharacters = 500

    /** Null leaves the note of the server as it is. */
    fun value(edited: String, baseline: String): String? = edited.trim().takeIf { it != baseline.trim() }

    /** Cut to what the server accepts. */
    fun capped(text: String): String {
        val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
        val end = characters.next(maxCharacters)
        return if (end == BreakIterator.DONE) text else text.substring(0, end)
    }
}

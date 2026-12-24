package dev.healthlog.android.models

import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/**
 * **`GET /api/insights/glp1-plateau`**.
 *
 * The server compares the weight over a fixed window once a GLP-1 medication has
 * been taken at one dose for at least that long, and answers null in every other
 * case. The app reads the figures as they come and works out none of them itself.
 */
@Serializable
data class Glp1Plateau(
    /**
     * The first word of the medication's name. The answer names no id, so this
     * word is all that ties it to a page. [belongs] is the one place that reads
     * it; an id replaces it there.
     */
    val drug: String,
    val doseValue: Double,
    val doseUnit: String,
    /** `YYYY-MM-DD`. */
    val doseSince: String,
    /** Kilograms over the window, negative for a loss. */
    val weightDeltaKg: Double,
    val readingsCount: Int,
) {
    /** The comparison, or null, and the window it uses. */
    @Serializable
    data class Answer(val plateau: Glp1Plateau? = null, val windowDays: Int)

    /**
     * Whether the figures are those of [to]. The server takes one of the active
     * GLP-1 medications and names it by its first word; with two of the same
     * first word nobody can say which, and neither page shows them.
     */
    fun belongs(to: Medication, among: List<Medication>): Boolean {
        if (!isCandidate(to) || firstWord(to.name) != drug) return false
        return among.none { it.id != to.id && isCandidate(it) && firstWord(it.name) == drug }
    }

    companion object {
        private fun isCandidate(medication: Medication): Boolean = medication.active && medication.treatmentClass == "GLP1"

        /** The server's own split: whitespace or an underscore ends the word. */
        fun firstWord(name: String): String {
            val trimmed = name.trimmingWhitespacesAndNewlines()
            return trimmed.dropWhile { it.isWhitespace() || it == '_' }.takeWhile { !it.isWhitespace() && it != '_' }.ifEmpty { trimmed }
        }
    }
}

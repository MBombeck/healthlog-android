package dev.healthlog.android.models

import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * The coach closes a reply with the numbers it cited, for the server alone:
 *
 *     ---KEYVALUES---
 *     Steps: 4200 [steps/day] (last 7 days)
 *     ---END---
 *
 * Texts written before the server took the block out of every answer are still
 * stored, so it goes wherever a text of the server is read. Without the closing
 * marker it runs to the end; a stray marker goes too. A text that was nothing
 * else reads as empty, which every caller already takes for "no text".
 */
object AIEvidenceBlock {
    internal const val openMarker = "---KEYVALUES---"
    internal const val closeMarker = "---END---"

    /** Without a marker the text comes back as it is. */
    fun stripped(text: String): String {
        if (openMarker !in text && closeMarker !in text) return text
        var rest = text
        val kept = StringBuilder()
        while (openMarker in rest) {
            kept.append(rest.substringBefore(openMarker))
            rest = rest.substringAfter(openMarker).substringAfter(closeMarker, missingDelimiterValue = "")
        }
        kept.append(rest)
        // A closing marker without its opening one.
        return tidy(kept.toString().replace(closeMarker, ""))
    }

    @JvmName("strippedOrNull")
    fun stripped(text: String?): String? = text?.let { stripped(it) }

    /** Folds the empty lines a block leaves behind. */
    private fun tidy(text: String): String {
        val lines = mutableListOf<String>()
        var previousBlank = false
        for (line in text.split('\n')) {
            val blank = line.isBlank()
            if (blank && previousBlank) continue
            lines += line
            previousBlank = blank
        }
        return lines.joinToString("\n").trimmingWhitespacesAndNewlines()
    }
}

package dev.healthlog.android.models

import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * The list of numbers the coach cites closes a reply between two markers. It
 * is for the server, which draws it as a strip; no prose shows it.
 */
object AIEvidenceBlock {
    const val openMarker = "---KEYVALUES---"
    const val closeMarker = "---END---"

    /** [text] without any such block. A text without a marker comes back as it is. */
    fun stripped(text: String): String {
        if (openMarker !in text && closeMarker !in text) return text
        var rest = text
        val kept = StringBuilder()
        while (openMarker in rest) {
            kept.append(rest.substringBefore(openMarker))
            val afterOpen = rest.substringAfter(openMarker)
            // The answer ended inside the block.
            rest = if (closeMarker in afterOpen) afterOpen.substringAfter(closeMarker) else ""
        }
        kept.append(rest)
        // A closing marker without its opening one.
        return tidy(kept.toString().replace(closeMarker, ""))
    }

    fun strippedOrNull(text: String?): String? = text?.let(::stripped)

    /** One blank line where the block left several, none at the ends. */
    private fun tidy(text: String): String {
        val lines = mutableListOf<String>()
        var previousBlank = false
        for (line in text.split('\n')) {
            val blank = line.all { it.isWhitespace() }
            if (blank && previousBlank) continue
            lines += line
            previousBlank = blank
        }
        return lines.joinToString("\n").trimmingWhitespacesAndNewlines()
    }
}

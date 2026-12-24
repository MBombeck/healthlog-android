package dev.healthlog.android.services.ai

/**
 * Puts the lines of a stream back together to events. One event may take
 * several `data:` lines, and some proxies swallow the empty line between
 * two events: then a new `data:` after a complete one begins the next.
 */
class SSEEventReassembler(private val isComplete: (String) -> Boolean = { it.isNotEmpty() }) {
    private val dataLines = mutableListOf<String>()

    /** The event this line completes, if it does. */
    fun feed(rawLine: String): String? {
        val line = rawLine.removeSuffix("\r")
        if (line.isEmpty()) return flush()
        // A comment, sent to keep the connection alive.
        if (line.startsWith(":")) return null
        val field = line.substringBefore(':')
        if (field != "data") return null
        val value = if (':' in line) line.substringAfter(':').removePrefix(" ") else ""
        val completed = if (':' in line && dataLines.isNotEmpty() && isComplete(dataLines.joinToString("\n"))) flush() else null
        dataLines += value
        return completed
    }

    fun flush(): String? {
        if (dataLines.isEmpty()) return null
        return dataLines.joinToString("\n").also { dataLines.clear() }
    }
}

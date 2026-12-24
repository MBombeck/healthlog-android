package dev.healthlog.android.services.vision

/** From the reader on the phone: what a bound ("< 0,5") is. The report itself is read by the server. */
object LabReportParser {
    data class Comparator(val text: String, val nextIndex: Int)

    /** "<0,5" or "< 0,5" at [at]. Null when it is none. */
    fun comparatorResult(tokens: List<String>, at: Int): Comparator? {
        val token = tokens[at]
        if (token.firstOrNull() !in setOf('<', '>', '≤', '≥')) return null
        val rest = token.drop(1)
        if (rest.isNotEmpty()) return if (number(rest) != null) Comparator(token, at + 1) else null
        val next = tokens.getOrNull(at + 1) ?: return null
        return if (number(next) != null) Comparator("${token.first()} $next", at + 2) else null
    }

    /** A printed number in either spelling. Of two kinds of marks the last is the decimal one, one kind twice groups, a single one is the decimal mark. */
    fun number(from: String): Double? {
        val trimmed = from.trim { it in "()[]{}:;" }
        val sign = if (trimmed.startsWith("-")) -1.0 else 1.0
        val body = trimmed.removePrefix("-").let { if (trimmed.startsWith("+")) it.drop(1) else it }
        if (!shape.matches(body)) return null
        val dots = body.count { it == '.' }
        val commas = body.count { it == ',' }
        val normalized = when {
            dots > 0 && commas > 0 -> {
                val decimal = if (body.lastIndexOf(',') > body.lastIndexOf('.')) ',' else '.'
                body.filter { it.isDigit() || it == decimal }.replace(decimal, '.')
            }
            dots + commas > 1 -> body.filter { it.isDigit() }
            else -> body.replace(',', '.')
        }
        return normalized.toDoubleOrNull()?.let { sign * it }
    }

    private val shape = Regex("[0-9]+([.,][0-9]+)*")
}

// omitted: LabScanCandidate, parse, parseLine, sections, numericCandidate, referenceRange, splitRangeToken, boundToken, isRangeSeparator, numericPrefix, isUnitToken, unitToken, qualitativePhrase, isHeaderLine, containsDate, isPlausibleAnalyte, cleanAnalyte, fold: reading a report on the phone

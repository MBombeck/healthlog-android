package dev.healthlog.android.util

import java.text.BreakIterator

/**
 * Swift's `split(separator:)`. It leaves out empty parts, so "08::00" has two;
 * Kotlin's `split` keeps them.
 */
fun String.splitOmittingEmpty(separator: Char, maxSplits: Int = Int.MAX_VALUE): List<String> {
    val parts = mutableListOf<String>()
    var start = 0
    for (index in indices) {
        if (this[index] != separator) continue
        if (parts.size == maxSplits) break
        if (index > start) parts += substring(start, index)
        start = index + 1
    }
    if (start < length) parts += substring(start)
    return parts
}

private val wholeNumber = Regex("[+-]?[0-9]+")

/**
 * Swift's `Int(text)`: ASCII digits with an optional sign, no spaces. A number
 * beyond 32 bits stops at the end of the range instead of being no number.
 */
fun String.swiftInt(): Int? {
    if (!wholeNumber.matches(this)) return null
    val limits = Int.MIN_VALUE.toBigInteger()..Int.MAX_VALUE.toBigInteger()
    return toBigInteger().coerceIn(limits).toInt()
}

/** `trimmingCharacters(in: .whitespaces)`: spaces and tabs, but no line breaks. */
fun String.trimmingWhitespaces(): String = trim { it == '\t' || Character.isSpaceChar(it) && it != ' ' && it != ' ' }

/** `trimmingCharacters(in: .whitespacesAndNewlines)`. */
fun String.trimmingWhitespacesAndNewlines(): String =
    trim { it in '\t'..'\r' || it == '\u0085' || Character.isSpaceChar(it) }

/** `text.count`: what a person sees as one character counts once, an emoji too. */
val String.swiftCount: Int
    get() {
        val characters = BreakIterator.getCharacterInstance().also { it.setText(this) }
        return generateSequence { characters.next().takeIf { it != BreakIterator.DONE } }.count()
    }

/** `String(text.prefix(n))`, counted the same way. */
fun String.swiftPrefix(count: Int): String {
    val characters = BreakIterator.getCharacterInstance().also { it.setText(this) }
    val end = characters.next(count)
    return if (count <= 0) "" else if (end == BreakIterator.DONE) this else substring(0, end)
}

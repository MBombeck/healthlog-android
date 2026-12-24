package dev.healthlog.android.util

import java.text.BreakIterator
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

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

/** `text.count`: what a person sees as one character counts as one, also an emoji. */
val String.characterCount: Int
    get() {
        val boundary = BreakIterator.getCharacterInstance().also { it.setText(this) }
        return generateSequence { boundary.next().takeIf { it != BreakIterator.DONE } }.count()
    }

/** `String(text.prefix(count))` */
fun String.prefixCharacters(count: Int): String {
    val end = BreakIterator.getCharacterInstance().also { it.setText(this) }.next(count)
    return if (end == BreakIterator.DONE) this else substring(0, end)
}

private val marks = Regex("\\p{Mn}+")

/** Case and accents aside, as `[.caseInsensitive, .diacriticInsensitive]` compares: "Kreatinin" and "KREÀTININ" are one. */
fun String.folded(): String = Normalizer.normalize(this, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT)

fun String.equalsFolded(other: String): Boolean = folded() == other.folded()

/** `localizedCaseInsensitiveCompare(_:)`: the order of the reader's language. */
fun localizedCaseInsensitiveOrder(locale: Locale = Locale.getDefault()): Comparator<String> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
    return Comparator { lhs, rhs -> collator.compare(lhs, rhs) }
}

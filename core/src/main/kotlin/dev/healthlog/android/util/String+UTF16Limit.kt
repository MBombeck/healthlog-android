package dev.healthlog.android.util

import java.text.BreakIterator

/**
 * The text cut to at most [toUTF16] UTF-16 units, the unit the server counts in,
 * and never inside a character: one emoji can be eleven units.
 */
fun String.limited(toUTF16: Int): String {
    if (length <= toUTF16) return this
    val boundary = BreakIterator.getCharacterInstance().also { it.setText(this) }
    return substring(0, if (boundary.isBoundary(toUTF16)) toUTF16 else boundary.preceding(toUTF16))
}

package dev.healthlog.android.models

import dev.healthlog.android.util.LocaleFormats
import java.util.Locale

// A form never changes a number nobody touched. A field opened with a stored
// number shortened for reading (0.125 as "0,12") sent the shortened number back
// when only the note beside it changed. Two rules keep the stored one whole.

/** The stored number as an edit field shows it: every significant digit, no grouping. Empty for no number. */
fun RecordedNumber.entryText(value: Double?, locale: Locale = Locale.getDefault()): String {
    if (value == null) return ""
    if (!value.isFinite() || value == 0.0) return LocaleFormats.current.ungroupedNumber(value, 0, 0, locale)
    val (rounded, fractionDigits) = precision(value, significantDigits = entrySignificantDigits)
    return LocaleFormats.current.ungroupedNumber(rounded, 0, fractionDigits, locale)
}

/** What a field sends: the stored number while its text is still the one it opened with, else what was typed. */
fun RecordedNumber.entryValue(typed: String, prefilled: String, stored: Double?, parsed: Double?): Double? =
    if (stored != null && typed == prefilled) stored else parsed

private const val entrySignificantDigits = 15

package dev.healthlog.android.screens.shared

import dev.healthlog.android.util.LocaleFormats
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** A Sunday. */
private val sunday = LocalDate.of(2026, 1, 4)

/** The weekdays from Sunday on: `veryShortWeekdaySymbols` is "EEEEE", `veryShortStandaloneWeekdaySymbols` "ccccc", `standaloneWeekdaySymbols` "cccc". */
internal fun weekdaySymbols(skeleton: String, locale: Locale): List<String> =
    (0L..6L).map { LocaleFormats.current.date(sunday.plusDays(it).atStartOfDay(ZoneOffset.UTC).toInstant(), skeleton, locale, ZoneOffset.UTC) }

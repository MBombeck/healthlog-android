package dev.healthlog.android.designsystem

import android.icu.text.DisplayContext
import android.icu.text.NumberFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/** "today", "yesterday", "3 days ago", "last month": a day by its distance, in the words of the language. */
fun HLDateFormat.Companion.relative(date: Instant, now: Instant = HLClock.now(), locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String {
    val days = calendar.days(from = calendar.startOfDay(now), to = calendar.startOfDay(date))
    val (amount, unit) = relativeComponents(days)
    return RelativeDateTimeFormatter.getInstance(
        ULocale.forLocale(locale), NumberFormat.getInstance(locale), RelativeDateTimeFormatter.Style.LONG, DisplayContext.CAPITALIZATION_NONE,
    ).format(amount.toDouble(), unit)
}

/** `.relative(presentation: .named)`: "3 hours ago" within a day, "in 21 hours" ahead, beyond it the day by its distance. */
fun HLDateFormat.Companion.relativeTime(date: Instant, now: Instant = HLClock.now(), locale: Locale = Locale.getDefault()): String {
    val seconds = date.timeIntervalSince(now)
    val (amount, unit) = when {
        abs(seconds) < 60 -> seconds to RelativeDateTimeFormatter.RelativeDateTimeUnit.SECOND
        abs(seconds) < 3600 -> seconds / 60 to RelativeDateTimeFormatter.RelativeDateTimeUnit.MINUTE
        abs(seconds) < 86400 -> seconds / 3600 to RelativeDateTimeFormatter.RelativeDateTimeUnit.HOUR
        else -> return relative(date, now, locale)
    }
    return RelativeDateTimeFormatter.getInstance(
        ULocale.forLocale(locale), NumberFormat.getInstance(locale), RelativeDateTimeFormatter.Style.LONG, DisplayContext.CAPITALIZATION_NONE,
    ).format(amount.toInt().toDouble(), unit)
}

/** `RelativeDateTimeFormatter` with `.named` and `.abbreviated`: "3 hr. ago" within a day, beyond it the full days that passed: "yesterday", "2 wk. ago". */
fun HLDateFormat.Companion.relativeShort(date: Instant, now: Instant = HLClock.now(), locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String {
    val seconds = date.timeIntervalSince(now)
    val (amount, unit) = when {
        abs(seconds) < 60 -> seconds.toInt() to RelativeDateTimeFormatter.RelativeDateTimeUnit.SECOND
        abs(seconds) < 3600 -> (seconds / 60).toInt() to RelativeDateTimeFormatter.RelativeDateTimeUnit.MINUTE
        abs(seconds) < 86400 -> (seconds / 3600).toInt() to RelativeDateTimeFormatter.RelativeDateTimeUnit.HOUR
        else -> relativeComponents(calendar.days(from = now, to = date))
    }
    return RelativeDateTimeFormatter.getInstance(
        ULocale.forLocale(locale), NumberFormat.getInstance(locale), RelativeDateTimeFormatter.Style.SHORT, DisplayContext.CAPITALIZATION_NONE,
    ).format(amount.toDouble(), unit)
}

/** Days up to a week, weeks up to five, months up to a year, then years. */
internal fun relativeComponents(days: Int): Pair<Int, RelativeDateTimeFormatter.RelativeDateTimeUnit> {
    val distance = abs(days)
    val sign = if (days < 0) -1 else 1
    return when {
        distance < 7 -> days to RelativeDateTimeFormatter.RelativeDateTimeUnit.DAY
        distance < 35 -> sign * (distance / 7) to RelativeDateTimeFormatter.RelativeDateTimeUnit.WEEK
        distance < 365 -> sign * maxOf(1, distance / 30) to RelativeDateTimeFormatter.RelativeDateTimeUnit.MONTH
        else -> sign * (distance / 365) to RelativeDateTimeFormatter.RelativeDateTimeUnit.YEAR
    }
}

private fun text(date: Instant, skeleton: String, locale: Locale, calendar: Calendar) = LocaleFormats.current.date(date, skeleton, locale, calendar.timeZone)

fun HLDateFormat.Companion.weekday(date: Instant, abbreviated: Boolean = false, locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String =
    text(date, if (abbreviated) "EEE" else "EEEE", locale, calendar)

fun HLDateFormat.Companion.weekdayDayMonth(date: Instant, locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String =
    text(date, "EEEEMMMd", locale, calendar)

fun HLDateFormat.Companion.monthYear(date: Instant, locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String =
    text(date, "yMMMM", locale, calendar)

fun HLDateFormat.Companion.month(date: Instant, abbreviated: Boolean, withYear: Boolean = false, locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String =
    text(date, (if (withYear) "y" else "") + if (abbreviated) "MMM" else "MMMM", locale, calendar)

fun HLDateFormat.Companion.year(date: Instant, locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String = text(date, "y", locale, calendar)

/** "3 to 9 Nov": the month once where both ends have it, the year only when one of them lies outside the current one. */
fun HLDateFormat.Companion.range(start: Instant, end: Instant, now: Instant = HLClock.now(), locale: Locale = Locale.getDefault(), calendar: Calendar = Calendar.current): String {
    val currentYear = calendar.day(now).year
    val withinCurrentYear = listOf(start, end).all { calendar.day(it).year == currentYear }
    val form = if (withinCurrentYear) "MMMd" else "yMMMd"
    val upper = text(end, form, locale, calendar)
    if (calendar.isDate(start, inSameDayAs = end)) return upper
    return HLNumberFormat.range(shortenedStart(text(start, form, locale, calendar), upper), upper)
}

/** The day alone, where everything after it is the same at both ends. */
internal fun shortenedStart(start: String, before: String): String {
    val startParts = start.split(' ')
    val endParts = before.split(' ')
    val same = startParts.size > 1 && startParts.size == endParts.size && startParts[0].firstOrNull()?.isDigit() == true && startParts.drop(1) == endParts.drop(1)
    return if (same) startParts[0] else start
}

// omitted: relativeFormatters: ICU keeps its own

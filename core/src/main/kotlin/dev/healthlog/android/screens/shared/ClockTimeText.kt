package dev.healthlog.android.screens.shared

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * A time of day the way the person's clock reads: 08:00 in German, 8:00 AM in
 * American English, or what the account's time format forces.
 *
 * It is a wall-clock time and no instant, so it is written on a fixed day in a
 * fixed zone: no change of the clocks can move it.
 */
object ClockTimeText {
    private val accountLocale: Locale get() = HLTimeFormat.current(UserDefaults.standard).formattingLocale

    fun text(hour: Int, minute: Int = 0, locale: Locale = accountLocale): String {
        val date = LocalDateTime.of(2001, 1, 1, 0, 0).plusHours(hour.toLong()).plusMinutes(minute.toLong())
        return HLTimeFormat.shortTime(date.toInstant(ZoneOffset.UTC), locale, ZoneOffset.UTC)
    }

    /** Times of day, the earliest first, on one line. */
    fun list(times: List<TimeOfDay>, locale: Locale = accountLocale): String =
        times.sorted().joinToString(", ") { text(it.hour, it.minute, locale) }

    /** A stored "HH:mm" in the person's hour cycle. Anything else is shown as it came. */
    fun wire(hhmm: String, locale: Locale = accountLocale): String {
        val (hour, minute) = parse(hhmm) ?: return hhmm
        return text(hour, minute, locale)
    }

    /** Hour and minute of "H:mm" or "HH:mm"; seconds are tolerated. */
    fun parse(hhmm: String): Pair<Int, Int>? {
        val parts = hhmm.trim().splitOmittingEmpty(':')
        if (parts.size < 2 || parts[0].length > 2 || parts[1].length != 2) return null
        val hour = parts[0].swiftInt() ?: return null
        val minute = parts[1].swiftInt() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }
}

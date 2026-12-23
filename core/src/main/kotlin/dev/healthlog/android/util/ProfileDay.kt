package dev.healthlog.android.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The server cuts every day in the account's zone, so a day key is read there
 * and never on the clock of the device.
 *
 * A date without a time (`YYYY-MM-DD`) arrives as midnight UTC. That is an
 * anchor for a day and no moment: compare it and name it in UTC only.
 *
 * Swift takes [timeZone] as the default of the functions below; here every
 * caller names a zone.
 */
object ProfileDay {
    /** The zone of the account. */
    val timeZone: ZoneId
        get() = ProfileTimeZoneBox.shared.current

    fun calendar(`in`: ZoneId): Calendar = Calendar(`in`)

    /** `YYYY-MM-DD` of the day [for] falls on. */
    fun key(`for`: Instant, timeZone: ZoneId): String = format(calendar(timeZone).day(`for`))

    fun startOfDay(`for`: Instant, timeZone: ZoneId): Instant = calendar(timeZone).startOfDay(`for`)

    /** The first moment of the day a key names, null for anything that is no date. */
    fun startOfDay(forKey: String, timeZone: ZoneId): Instant? =
        anchor(forKey)?.let { utcCalendar.day(it).atStartOfDay(timeZone).toInstant() }

    /** The key [addingDays] later. No zone is involved, so none can move it. */
    fun key(key: String, addingDays: Int): String {
        val anchor = anchor(key) ?: return key
        return key(ofAnchor = utcCalendar.dateByAddingDays(addingDays, to = anchor))
    }

    // MARK: Date-only anchors (UTC midnight)

    /** Midnight UTC of a key, null for a day the calendar does not have. */
    fun anchor(forKey: String): Instant? {
        val parts = forKey.splitOmittingEmpty('-')
        if (parts.size != 3) return null
        val year = parts[0].swiftInt() ?: return null
        val month = parts[1].swiftInt() ?: return null
        val day = parts[2].swiftInt() ?: return null
        if (year !in 0..9999 || month !in 1..12 || day !in 1..31) return null
        val date = utcCalendar.date(year = year, month = month, day = day)
        val written = String.format(Locale.ROOT, "%04d-%02d-%02d", year, month, day)
        return date.takeIf { key(ofAnchor = it) == written }
    }

    fun key(ofAnchor: Instant): String = format(utcCalendar.day(ofAnchor))

    /** The anchor of the day [for] falls on in [timeZone]. */
    fun anchor(`for`: Instant, timeZone: ZoneId): Instant = anchor(forKey = key(`for`, timeZone)) ?: `for`

    val utcCalendar = Calendar.utc

    private fun format(day: LocalDate): String =
        String.format(Locale.ROOT, "%04d-%02d-%02d", day.year, day.monthValue, day.dayOfMonth)
}

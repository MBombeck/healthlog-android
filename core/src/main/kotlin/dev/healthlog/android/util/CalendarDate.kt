package dev.healthlog.android.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * A date without a time of day. The server stores it at noon or midnight UTC
 * and means the date in UTC, the same everywhere. Read on the clock of the
 * device it would be the day before in New York and the day after in Auckland.
 */
object CalendarDate {
    /** The date a wire value names, a key or a moment. Null for anything else. */
    fun components(raw: String): LocalDate? {
        if (raw.length == 10) return ProfileDay.anchor(forKey = raw)?.let { components(ofStored = it) }
        return iso8601WithFractional(raw)?.let { components(ofStored = it) }
    }

    fun components(ofStored: Instant): LocalDate = ProfileDay.utcCalendar.day(ofStored)

    /** Noon of that day on the clock of [calendar]: every reader of the device sees the right date. */
    fun localDay(raw: String, calendar: Calendar = Calendar.current): Instant? = components(raw)?.let { localDay(it, calendar) }

    fun localDay(ofStored: Instant, calendar: Calendar = Calendar.current): Instant = localDay(components(ofStored), calendar)

    /** Midnight of the stated day, for a day whose start matters (a window, a heatmap cell); [localDay] is noon. */
    fun localMidnight(raw: String, calendar: Calendar = Calendar.current): Instant? = components(raw)?.atStartOfDay(calendar.timeZone)?.toInstant()

    /** The first day the server takes for a birthday, a dose or an exam: noon of 1 January 1900. */
    fun earliestAccepted(calendar: Calendar = Calendar.current): Instant = localDay(LocalDate.of(1900, 1, 1), calendar)

    /** `YYYY-MM-DD` of a day the person picked. */
    fun key(forPicked: Instant, calendar: Calendar = Calendar.current): String {
        val day = calendar.day(forPicked)
        return String.format(Locale.ROOT, "%04d-%02d-%02d", day.year, day.monthValue, day.dayOfMonth)
    }

    /** Exactly midnight or noon UTC, which is how a date without a time is stored. */
    fun isAnchor(instant: Instant): Boolean {
        val ofDay = Math.floorMod(instant.toEpochMilli(), 86_400_000L)
        return ofDay == 0L || ofDay == 43_200_000L
    }

    /** A date of birth: anchored by its UTC date, a moment of an older app by its day in the account's zone. */
    fun birthDay(ofStored: Instant, accountTimeZone: ZoneId, calendar: Calendar = Calendar.current): Instant =
        if (isAnchor(ofStored)) localDay(ofStored, calendar) else localDay(ProfileDay.calendar(accountTimeZone).day(ofStored), calendar)

    private fun localDay(parts: LocalDate, calendar: Calendar): Instant = parts.atTime(LocalTime.NOON).atZone(calendar.timeZone).toInstant()
}

// omitted: localMidnight: the start of a day stands in MeasurementSeries+DeviceDays
// inlined: pickedParts: key(forPicked)
// omitted: wireDays: LocalDate counts Gregorian years on every phone

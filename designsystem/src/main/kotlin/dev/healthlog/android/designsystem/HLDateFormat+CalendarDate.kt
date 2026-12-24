package dev.healthlog.android.designsystem

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.UserDefaults
import java.time.Instant

/** A day the server sent without a time, in the person's date style: the same day in every zone. What cannot be read is shown as it came. */
fun HLDateFormat.Companion.calendarDate(
    raw: String,
    style: HLDateFormat.Style = HLDateFormat.Style.abbreviated,
    calendar: Calendar = Calendar.current,
    defaults: UserDefaults = UserDefaults.standard,
): String {
    val day = CalendarDate.localDay(raw, calendar = calendar) ?: return raw
    return current(defaults).formatDate(day, style, timeZone = calendar.timeZone)
}

/** The same for a day that is already read as a moment, at midnight or noon UTC. */
fun HLDateFormat.Companion.calendarDate(
    ofStored: Instant,
    style: HLDateFormat.Style = HLDateFormat.Style.abbreviated,
    calendar: Calendar = Calendar.current,
    defaults: UserDefaults = UserDefaults.standard,
): String = current(defaults).formatDate(CalendarDate.localDay(ofStored = ofStored, calendar = calendar), style, timeZone = calendar.timeZone)

/** A moment, by the day it has in the zone of [calendar]. */
fun HLDateFormat.Companion.instantDate(
    instant: Instant,
    style: HLDateFormat.Style = HLDateFormat.Style.abbreviated,
    calendar: Calendar = Calendar.current,
    defaults: UserDefaults = UserDefaults.standard,
): String = current(defaults).formatDate(instant, style, timeZone = calendar.timeZone)

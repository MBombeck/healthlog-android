package dev.healthlog.android.screens.insights.bloodpressureweek

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import java.time.Instant

object BloodPressureWeekWording {
    /** Before four in the morning the day of the server is still the last one. Then the sheet names the day the week starts on. */
    fun startAtNight(first: BloodPressureWeekStart.FirstDay, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): String? {
        if (now.atZone(calendar.timeZone).hour >= dayBegins) return null
        val day = calendar.dateByAddingDays(if (first == BloodPressureWeekStart.FirstDay.today) -1 else 0, to = now)
        return localized("bpWeek.startsOn %@", HLDateFormat.weekday(day, calendar = calendar))
    }

    /** `BloodPressureWeekStart.dayBegins`: a reading before this hour belongs to the day before. */
    const val dayBegins = 4
}
// omitted: part, state, reason, weekday, position, pair, citedReference, CitedReference, spokenRow: the words of the card of the running week

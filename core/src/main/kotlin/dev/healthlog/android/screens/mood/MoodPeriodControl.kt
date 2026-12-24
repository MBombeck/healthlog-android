package dev.healthlog.android.screens.mood

import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** The periods of every page with a series. */
typealias MoodPeriod = HLTimeRange

fun HLTimeRange.filter(entries: List<MoodEntry>, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): List<MoodEntry> {
    val cutoff = calendar.dateByAddingDays(-rawValue, to = calendar.startOfDay(now))
    return entries.filter { it.recordedAt >= cutoff }
}

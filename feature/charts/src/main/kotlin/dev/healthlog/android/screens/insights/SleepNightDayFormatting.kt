package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.util.localized

/** Minutes of sleep in words. */
object SleepDurationFormat {
    /** "7 h 12 min" or "45 min"; a dash for none. */
    fun hoursMinutes(minutes: Int?): String {
        if (minutes == null || minutes <= 0) return HLValueFormat.placeholder
        val hours = minutes / 60
        val mins = minutes % 60
        return if (hours > 0) localized("sleep.duration.hm %lld %lld", hours, mins) else localized("sleep.duration.m %lld", mins)
    }
    // omitted: clockTime: the times of the sleep rhythm, with the page of the night
}

// omitted: SleepNightDay, dayKey, displayDate, label, labelStyle, localAnchor: the date of a night, with the page of the night

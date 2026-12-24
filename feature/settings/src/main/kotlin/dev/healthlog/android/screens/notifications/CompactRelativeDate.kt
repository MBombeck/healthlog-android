package dev.healthlog.android.screens.notifications

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** "5min ago", "2h ago", "3d ago": short enough to stand between two other lines. A moment ahead reads as now. */
object CompactRelativeDate {
    fun string(from: Instant, relativeTo: Instant = HLClock.now()): String {
        val seconds = relativeTo.timeIntervalSince(from).rounded().toLong()
        val minutes = seconds / 60
        val hours = minutes / 60
        val days = hours / 24
        return when {
            seconds < 60 -> localized("compact.relative.now")
            minutes < 60 -> localized("compact.relative.minutes", minutes)
            hours < 24 -> localized("compact.relative.hours", hours)
            days < 7 -> localized("compact.relative.days", days)
            else -> localized("compact.relative.weeks", days / 7)
        }
    }
}

// inlined: interval, weeks: read in place

package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId

/** Which days of the calendar are asked for. */
data class CycleCalendarWindow(val from: String, val to: String, val dayAnchor: String) {
    companion object {
        /** The longest stretch the server gives. */
        const val maxSpanDays = 400

        /** 90 days back, 180 ahead. */
        val default: CycleCalendarWindow
            get() = around(today = todayKey())

        internal fun around(today: String) = CycleCalendarWindow(from = shifted(today, days = -90), to = shifted(today, days = 180), dayAnchor = today)

        /** A window that holds the shown month whole, and is the usual one as long as that does. */
        fun covering(monthStart: String, monthEnd: String, today: String = todayKey()): CycleCalendarWindow {
            val base = around(today)
            if (monthStart >= base.from && monthEnd <= base.to) return base
            if (monthStart < base.from) {
                val to = minOf(base.to, shifted(monthStart, days = maxSpanDays))
                return CycleCalendarWindow(from = monthStart, to = maxOf(to, monthEnd), dayAnchor = today)
            }
            val from = maxOf(base.from, shifted(monthEnd, days = -maxSpanDays))
            return CycleCalendarWindow(from = minOf(from, monthStart), to = monthEnd, dayAnchor = today)
        }

        /** For the month [date] falls in. */
        fun covering(month: Instant, timeZone: ZoneId = ProfileDay.timeZone): CycleCalendarWindow {
            val first = month.atZone(timeZone).toLocalDate().withDayOfMonth(1)
            return covering(monthStart = first.toString(), monthEnd = first.withDayOfMonth(first.lengthOfMonth()).toString())
        }

        /** Today by the account's day. */
        fun todayKey(date: Instant = HLClock.now(), timeZone: ZoneId = ProfileDay.timeZone): String = ProfileDay.key(date, timeZone)

        private fun shifted(day: String, days: Int): String = ProfileDay.key(day, addingDays = days)
    }
}

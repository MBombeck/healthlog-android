package dev.healthlog.android.screens.charts

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.CoachReadStrip
import dev.healthlog.android.models.CoachReadStrip.Baseline.Placement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import java.time.Instant

/**
 * The usual range as the first sentence of the chart card. Only when the server
 * says whether the latest reading is from today; an older one is named by its
 * date. Without a baseline there is no sentence.
 */
object ChartCoachReadLine {
    fun text(strip: CoachReadStrip?, kind: MetricKind, units: UnitPreferences, calendar: Calendar = Calendar.current): String? {
        val baseline = strip?.baseline ?: return null
        val isToday = baseline.latestIsToday ?: return null
        fun number(value: Double) = MetricValueFormatter.formatScalar(value, kind, units)
        val low = number(baseline.low)
        val high = number(baseline.high)
        val unit = MetricValueFormatter.unitSuffix(kind, units)
        // The sentence ends on the reading, far from the unit of the range.
        val value = if (unit.isEmpty()) number(baseline.latest) else "${number(baseline.latest)} $unit"
        val steady = low == high
        if (baseline.isSameHours) return sameHours(baseline.placement, low, high, unit, value)
        if (!isToday) {
            val date = baseline.latestDate?.let { dayText(it, calendar) } ?: return null
            return if (steady) steadyLatest(baseline.placement, low, unit, date, value) else latest(baseline.placement, low, high, unit, date, value)
        }
        return if (steady) steadyToday(baseline.placement, low, unit, value) else today(baseline.placement, low, high, unit, value)
    }

    /** "3. November" for a `YYYY-MM-DD`, read as a day of the calendar, with the year when it is another one. */
    fun dayText(dayKey: String, calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): String? {
        val parts = dayKey.splitOmittingEmpty('-').mapNotNull { it.swiftInt() }
        if (parts.size != 3 || dayKey.length != 10) return null
        val date = calendar.date(year = parts[0], month = parts[1], day = parts[2])
        return HLDateFormat.appendingYearIfNeeded(date, "MMMMd", now, AppLanguage.current.formattingLocale, calendar)
    }

    private fun today(placement: Placement, low: String, high: String, unit: String, value: String): String = when (placement) {
        Placement.within -> localized("insights.coachRead.today.within %@ %@ %@ %@", low, high, unit, value)
        Placement.above -> localized("insights.coachRead.today.above %@ %@ %@ %@", low, high, unit, value)
        Placement.below -> localized("insights.coachRead.today.below %@ %@ %@ %@", low, high, unit, value)
    }

    private fun steadyToday(placement: Placement, low: String, unit: String, value: String): String = when (placement) {
        Placement.within -> localized("insights.coachRead.steady.within %@ %@ %@", low, unit, value)
        Placement.above -> localized("insights.coachRead.steady.above %@ %@ %@", low, unit, value)
        Placement.below -> localized("insights.coachRead.steady.below %@ %@ %@", low, unit, value)
    }

    private fun latest(placement: Placement, low: String, high: String, unit: String, date: String, value: String): String = when (placement) {
        Placement.within -> localized("insights.coachRead.latest.within %@ %@ %@ %@ %@", low, high, unit, date, value)
        Placement.above -> localized("insights.coachRead.latest.above %@ %@ %@ %@ %@", low, high, unit, date, value)
        Placement.below -> localized("insights.coachRead.latest.below %@ %@ %@ %@ %@", low, high, unit, date, value)
    }

    private fun steadyLatest(placement: Placement, low: String, unit: String, date: String, value: String): String = when (placement) {
        Placement.within -> localized("insights.coachRead.steadyLatest.within %@ %@ %@ %@", low, unit, date, value)
        Placement.above -> localized("insights.coachRead.steadyLatest.above %@ %@ %@ %@", low, unit, date, value)
        Placement.below -> localized("insights.coachRead.steadyLatest.below %@ %@ %@ %@", low, unit, date, value)
    }

    private fun sameHours(placement: Placement, low: String, high: String, unit: String, value: String): String = when (placement) {
        Placement.within -> localized("insights.coachRead.sameHours.within %@ %@ %@ %@", low, high, unit, value)
        Placement.above -> localized("insights.coachRead.sameHours.above %@ %@ %@ %@", low, high, unit, value)
        Placement.below -> localized("insights.coachRead.sameHours.below %@ %@ %@ %@", low, high, unit, value)
    }
}

package dev.healthlog.android.designsystem

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.bucketFirstDay
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Where the dates of a time axis stand: on whole hours, days, weeks, months or years, a few of them, clear of both edges. */
internal object HLChartDateAxis {
    enum class Component { minute, hour, day, weekOfYear, month, year }

    data class Step(val component: Component, val value: Int) {
        val approximateSeconds: Double
            get() = value * when (component) {
                Component.minute -> 60.0
                Component.hour -> 3600.0
                Component.day -> 86400.0
                Component.weekOfYear -> 7 * 86400.0
                Component.month -> 30.44 * 86400
                Component.year -> 365.25 * 86400
            }

        /** The skeleton of the label. */
        val format: String
            get() = when (component) {
                Component.minute, Component.hour -> "jm"
                Component.day, Component.weekOfYear -> "MMMd"
                Component.month -> if (value >= 6) "yyMMM" else "MMM"
                Component.year -> "y"
            }
    }

    val steps: List<Step> = listOf(5, 10, 15, 30).map { Step(Component.minute, it) } +
        listOf(1, 2, 3, 6, 12).map { Step(Component.hour, it) } +
        listOf(1, 2).map { Step(Component.day, it) } +
        listOf(1, 2).map { Step(Component.weekOfYear, it) } +
        listOf(1, 2, 3, 6).map { Step(Component.month, it) } +
        listOf(1, 2, 5, 10).map { Step(Component.year, it) }

    /** The most steps a span is cut into. */
    const val maximumSteps = 4.5

    /** The part of the span at either end that stays without a label. */
    const val edgeMargin = 0.125

    fun step(forSpan: Double): Step = steps.firstOrNull { forSpan / it.approximateSeconds <= maximumSteps } ?: steps.last()

    fun ticks(from: Instant, to: Instant, calendar: Calendar = Calendar.current): List<Instant> {
        val span = to.timeIntervalSince(from)
        if (span <= 0) return emptyList()
        val step = step(span)
        val lower = from.addingTimeInterval(span * edgeMargin)
        val upper = to.addingTimeInterval(-span * edgeMargin)
        var tick = alignedStart(from, step, calendar)
        val ticks = mutableListOf<Instant>()
        // Bounded: the span holds at most `maximumSteps` steps plus the lead-in.
        repeat(32) {
            if (tick > upper) return ticks
            if (tick >= lower) ticks += tick
            tick = next(tick, step, calendar.timeZone)
        }
        return ticks
    }

    private fun next(tick: Instant, step: Step, zone: ZoneId): Instant {
        val local = tick.atZone(zone)
        val value = step.value.toLong()
        return when (step.component) {
            Component.minute -> tick.plus(value, ChronoUnit.MINUTES)
            Component.hour -> tick.plus(value, ChronoUnit.HOURS)
            Component.day -> local.plusDays(value).toInstant()
            Component.weekOfYear -> local.plusWeeks(value).toInstant()
            Component.month -> local.plusMonths(value).toInstant()
            Component.year -> local.plusYears(value).toInstant()
        }
    }

    /** The last whole step at or before [onOrBefore]. */
    fun alignedStart(onOrBefore: Instant, step: Step, calendar: Calendar): Instant {
        val zone = calendar.timeZone
        val local = onOrBefore.atZone(zone)
        val day = local.toLocalDate()
        return when (step.component) {
            Component.minute -> local.truncatedTo(ChronoUnit.MINUTES).minusMinutes(local.minute.toLong() % step.value).toInstant()
            Component.hour -> local.truncatedTo(ChronoUnit.HOURS).minusHours(local.hour.toLong() % step.value).toInstant()
            Component.day -> calendar.startOfDay(onOrBefore)
            Component.weekOfYear -> day.with(TemporalAdjusters.previousOrSame(HLWeekStart.bucketFirstDay())).atStartOfDay(zone).toInstant()
            Component.month -> day.withDayOfMonth(1).minusMonths((day.monthValue - 1L) % step.value).atStartOfDay(zone).toInstant()
            Component.year -> day.withDayOfYear(1).minusYears(day.year.toLong() % step.value).atStartOfDay(zone).toInstant()
        }
    }

    /** From XXL on every other label. */
    fun showsLabel(index: Int, dynamicTypeSize: DynamicTypeSize): Boolean = dynamicTypeSize < DynamicTypeSize.xxLarge || index % 2 == 0

    /** The ticks of the time-of-day axis: the rule of the dates, counted in [timeZone]. */
    fun clockTicks(range: ClosedRange<Instant>, timeZone: ZoneId?): List<Instant> = ticks(range.start, range.endInclusive, zoned(timeZone))

    /** The words under one tick of the time-of-day axis, in the person's 12 or 24 hour form. */
    fun clockLabel(date: Instant, timeZone: ZoneId?): String =
        HLTimeFormat.shortTime(date, locale = HLTimeFormat.current(UserDefaults.standard).formattingLocale, timeZone = timeZone ?: HLClock.zone())

    // inlined: marks: HLChart draws them
    // inlined: clockMarks, HLChartClockAxisLabel: HLChart with showsHours
    // inlined: HLChartDateAxisLabel: HLChart writes the label
    /** The calendar of [timeZone], or of the device. */
    fun zoned(timeZone: ZoneId?): Calendar = Calendar(timeZone ?: HLClock.zone())
}
// inlined: hlText: HLChart writes the labels in HLTextRole.chartAxis
// inlined: role chartAxis 0 of 2: HLChart writes the labels

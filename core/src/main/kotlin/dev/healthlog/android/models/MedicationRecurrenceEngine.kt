package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId

/**
 * Which doses a schedule has between two moments. The mirror of the server's
 * `recurrence.ts`, in the same order of kinds: once, rolling, calendar, the
 * old weekday rows.
 *
 * Times are times on the clock of the account's zone, not of the device.
 */
object MedicationRecurrenceEngine {
    /** One dose. */
    data class Occurrence(
        val at: Instant,
        /** Until when it is still in its window. */
        val graceUntil: Instant,
        val timeOfDay: TimeOfDay,
    )

    /** What the engine needs of the medication. */
    data class Context(
        val startsOn: Instant?,
        val endsOn: Instant?,
        val oneShot: Boolean,
        val createdAt: Instant?,
        /** The last dose taken; a rolling plan counts from it. */
        val lastIntakeAt: Instant?,
        val timeZone: ZoneId,
        /** The server's own next dose. Wins in [nextOccurrence] for a plan with one dose ahead. */
        val serverNextDueAt: Instant? = null,
        /**
         * A rolling entry beside another kind. The last dose taken may be one of the other entry, so nothing here says
         * when the rolling one is due: only the server's date does.
         */
        val rollingIsTheServers: Boolean = false,
    ) {
        /** Without a creation date the plan starts now, never with a backlog. */
        constructor(medication: Medication, timeZone: ZoneId, now: Instant = HLClock.now()) : this(
            startsOn = medication.startsOn,
            endsOn = medication.endsOn,
            oneShot = medication.oneShot,
            createdAt = medication.createdAt ?: now,
            lastIntakeAt = medication.lastTakenAt,
            timeZone = timeZone,
            serverNextDueAt = medication.nextDueAt,
            rollingIsTheServers = medication.schedule.entries.let { all -> all.any { it.cadence is Cadence.Rolling } && all.any { it.cadence !is Cadence.Rolling } },
        )
    }

    /** Whether one reminder ahead is planned for it instead of a repeating one. */
    internal fun isSingleSlotCadence(cadence: Cadence, oneShot: Boolean): Boolean {
        if (oneShot) return true
        return when (cadence) {
            is Cadence.Rolling, is Cadence.OneShot, is Cadence.Monthly, is Cadence.EveryNMonths, is Cadence.Yearly, is Cadence.Cyclic -> true
            is Cadence.EveryNWeeks -> cadence.interval > 1
            is Cadence.Legacy -> cadence.intervalWeeks > 1
            is Cadence.Daily, is Cadence.Weekdays, is Cadence.AsNeeded -> false
        }
    }

    private const val dayInterval = 24L * 60 * 60
    private const val defaultGraceMinutes = 60
    private const val maxChunks = 80

    // MARK: Public API

    /** Every dose in the range, both ends included, in order of time. */
    fun occurrences(range: ClosedRange<Instant>, entry: ScheduleEntry, context: Context): List<Occurrence> {
        val from = range.start
        val to = range.endInclusive
        if (to < from) return emptyList()

        if (entry.cadence == Cadence.AsNeeded) return emptyList()
        if (context.oneShot || entry.cadence == Cadence.OneShot) return expandOneShot(entry, context, from, to)
        if (entry.cadence is Cadence.Rolling) return expandRolling(entry, entry.cadence.intervalDays, context, from, to)
        return expandCalendar(entry, context, from, to)
    }

    /** The next dose after [after], or null when the course is over. Looks at most ten years ahead. */
    fun nextOccurrence(after: Instant, entry: ScheduleEntry, context: Context): Occurrence? {
        if (entry.cadence == Cadence.AsNeeded) return null

        val serverNext = context.serverNextDueAt
        if (serverNext != null && serverNext > after && isSingleSlotCadence(entry.cadence, oneShot = context.oneShot)) {
            val courseEnd = endOfCourse(context)
            if (courseEnd != null && serverNext > courseEnd) return null
            val time = entry.timesOfDay.firstOrNull() ?: entry.windowStart
            return makeOccurrence(at = serverNext, time = time, entry = entry)
        }

        val hardCap = after.plusSeconds(365 * 10 * dayInterval)
        val limit = endOfCourse(context)?.let { minOf(it, hardCap) } ?: hardCap
        val cursorStart = after.plusSeconds(1)

        if (context.oneShot || entry.cadence == Cadence.OneShot || entry.cadence is Cadence.Rolling) {
            // Once the course is over the range is empty. iOS 1.7.0 stops with an error here, a Swift range cannot be.
            return occurrences(cursorStart..limit, entry = entry, context = context).firstOrNull { it.at > after }
        }

        val chunk = 90 * dayInterval
        var cursor = cursorStart
        var chunks = 0
        while (cursor <= limit) {
            if (chunks >= maxChunks) return null
            chunks += 1
            val chunkEnd = minOf(cursor.plusSeconds(chunk), limit)
            occurrences(cursor..chunkEnd, entry = entry, context = context).firstOrNull { it.at > after }?.let { return it }
            cursor = chunkEnd.plusSeconds(1)
        }
        return null
    }

    /** Whether a dose falls on the account's day that holds [day]. */
    fun firesOn(day: Instant, entry: ScheduleEntry, context: Context): Boolean {
        val calendar = Calendar(context.timeZone)
        val start = calendar.startOfDay(day)
        val end = calendar.dateByAddingDays(1, to = start)
        return occurrences(start..end.minusSeconds(1), entry = entry, context = context).isNotEmpty()
    }

    // MARK: One-shot

    private fun expandOneShot(entry: ScheduleEntry, context: Context, from: Instant, to: Instant): List<Occurrence> {
        val calendar = profileCalendar(context)
        val day = anchorDay(context, calendar = calendar, fallback = from)
        val slots = mutableListOf<Occurrence>()
        for (time in entry.effectiveTimes) {
            val at = applyTime(time, toDay = day, calendar = calendar)
            if (at < from || at > to) continue
            slots += makeOccurrence(at = at, time = time, entry = entry)
        }
        return slots.sortedBy { it.at }
    }

    // MARK: Rolling

    private fun expandRolling(entry: ScheduleEntry, intervalDays: Int, context: Context, from: Instant, to: Instant): List<Occurrence> {
        if (intervalDays <= 0 || context.rollingIsTheServers) return emptyList()
        val calendar = profileCalendar(context)
        // Days on the clock after the local day of the last dose, not N times
        // 24 hours: a late dose must not slip to the neighbouring day when the
        // clocks change. Without a dose yet the start day itself is due.
        val day = if (context.lastIntakeAt != null) {
            calendar.startOfDay(calendar.dateByAddingDays(intervalDays, to = calendar.startOfDay(context.lastIntakeAt)))
        } else {
            anchorDay(context, calendar = calendar, fallback = from)
        }
        val endDay = courseEndDay(context, calendar = calendar)
        if (endDay != null && day > endDay) return emptyList()
        val time = entry.timesOfDay.firstOrNull() ?: entry.windowStart
        val at = applyTime(time, toDay = day, calendar = calendar)
        if (at < from || at > to) return emptyList()
        return listOf(makeOccurrence(at = at, time = time, entry = entry))
    }

    // MARK: Calendar (daily / weekly / monthly / yearly / legacy)

    private fun expandCalendar(entry: ScheduleEntry, context: Context, from: Instant, to: Instant): List<Occurrence> {
        val calendar = profileCalendar(context)

        // Every bound below is a day of the account's calendar.
        val anchor = anchorDay(context, calendar = calendar, fallback = from)
        val startsOnFloor = context.startsOn?.let { courseDay(it, calendar = calendar) }
        val endsOnDay = courseEndDay(context, calendar = calendar)

        // One day more on both sides, so a time that lands inside is not missed.
        val iterStart = calendar.dateByAddingDays(-1, to = calendar.startOfDay(from))
        val iterEnd = calendar.dateByAddingDays(1, to = calendar.startOfDay(to))

        val times = entry.effectiveTimes
        val slots = mutableListOf<Occurrence>()
        var day = calendar.startOfDay(iterStart)
        val endDay = calendar.startOfDay(iterEnd)

        while (day <= endDay) {
            val current = day
            day = calendar.dateByAddingDays(1, to = day)
            if (startsOnFloor != null && current < startsOnFloor) continue
            // The whole last day still counts, the evening included.
            if (endsOnDay != null && current > endsOnDay) continue
            if (!dayMatches(current, cadence = entry.cadence, anchor = anchor, calendar = calendar)) continue
            for (time in times) {
                val at = applyTime(time, toDay = current, calendar = calendar)
                if (at < from || at > to) continue
                slots += makeOccurrence(at = at, time = time, entry = entry)
            }
        }
        return slots.sortedBy { it.at }
    }

    private fun dayMatches(day: Instant, cadence: Cadence, anchor: Instant, calendar: Calendar): Boolean = when (cadence) {
        is Cadence.Daily -> true
        is Cadence.Weekdays -> cadence.days.isEmpty() || weekday(of = day, calendar) in cadence.days
        is Cadence.EveryNWeeks ->
            // The server expands this with rrule.js, whose week starts on Monday.
            (cadence.days.isEmpty() || weekday(of = day, calendar) in cadence.days) &&
                weekPhaseMatches(day, anchor = anchor, interval = maxOf(1, cadence.interval), calendar = calendar, weekStartsOn = Weekday.mon)
        is Cadence.Monthly, is Cadence.EveryNMonths, is Cadence.Yearly ->
            monthlyClusterMatches(day, cadence = cadence, anchor = anchor, calendar = calendar)
        is Cadence.Legacy ->
            if (!cadence.days.isNullOrEmpty() && weekday(of = day, calendar) !in cadence.days) {
                false
            } else if (cadence.intervalWeeks <= 1) {
                true
            } else {
                // The server's older walker counts weeks from Sunday.
                weekPhaseMatches(day, anchor = anchor, interval = cadence.intervalWeeks, calendar = calendar, weekStartsOn = Weekday.sun)
            }
        is Cadence.Cyclic ->
            cyclicOnWeek(day, weeksOn = cadence.weeksOn, weeksOff = cadence.weeksOff, anchor = anchor, calendar = calendar)
        is Cadence.Rolling, is Cadence.OneShot, is Cadence.AsNeeded -> false
    }

    private fun monthlyClusterMatches(day: Instant, cadence: Cadence, anchor: Instant, calendar: Calendar): Boolean = when (cadence) {
        // Not clamped: a month without a 31st has no dose, as on the server.
        is Cadence.Monthly -> calendar.day(day).dayOfMonth == cadence.day
        is Cadence.EveryNMonths ->
            calendar.day(day).dayOfMonth == cadence.day &&
                monthPhaseMatches(day, anchor = anchor, interval = maxOf(1, cadence.interval), calendar = calendar)
        is Cadence.Yearly -> calendar.day(day).monthValue == cadence.month && calendar.day(day).dayOfMonth == cadence.day
        else -> false
    }

    /** Counts blocks of seven days from the start day itself, not from the week it lies in. */
    private fun cyclicOnWeek(day: Instant, weeksOn: Int, weeksOff: Int, anchor: Instant, calendar: Calendar): Boolean {
        if (weeksOn <= 0) return false
        val period = weeksOn + weeksOff
        if (period <= weeksOn) return true // no weeks off
        val days = calendarDays(from = anchor, to = day, calendar = calendar)
        // A day before the start lies in block -1, not 0.
        val weeks = if (days >= 0) days / 7 else -((-days + 6) / 7)
        val phase = ((weeks % period) + period) % period
        return phase < weeksOn
    }

    // MARK: Phase helpers

    /** Weeks since the one that holds [anchor]. Counted in days, so a week with a clock change is one week. */
    private fun weekPhaseMatches(day: Instant, anchor: Instant, interval: Int, calendar: Calendar, weekStartsOn: Weekday): Boolean {
        val dayWeek = startOfWeek(day, startsOn = weekStartsOn, calendar)
        val anchorWeek = startOfWeek(anchor, startsOn = weekStartsOn, calendar)
        val weeks = calendarDays(from = anchorWeek, to = dayWeek, calendar = calendar) / 7
        val phase = ((weeks % interval) + interval) % interval
        return phase == 0
    }

    private fun monthPhaseMatches(day: Instant, anchor: Instant, interval: Int, calendar: Calendar): Boolean {
        val a = calendar.day(calendar.startOfDay(anchor))
        val d = calendar.day(day)
        val months = (d.year - a.year) * 12 + (d.monthValue - a.monthValue)
        val phase = ((months % interval) + interval) % interval
        return phase == 0
    }

    private fun startOfWeek(day: Instant, startsOn: Weekday, calendar: Calendar): Instant {
        val start = calendar.startOfDay(day)
        val weekdayIndex = calendar.weekday(start) - 1
        val back = (weekdayIndex - startsOn.rawValue + 7) % 7
        return calendar.dateByAddingDays(-back, to = start)
    }

    private fun calendarDays(from: Instant, to: Instant, calendar: Calendar): Int = calendar.days(from = from, to = to)

    private fun weekday(of: Instant, calendar: Calendar): Weekday =
        Weekday.fromRawValue(calendar.weekday(of) - 1) ?: Weekday.sun

    // MARK: Time-of-day + grace

    private fun applyTime(time: TimeOfDay, toDay: Instant, calendar: Calendar): Instant =
        calendar.dateBySettingTime(time.hour, time.minute, of = toDay)

    internal val utcCalendar = Calendar.utc

    private fun makeOccurrence(at: Instant, time: TimeOfDay, entry: ScheduleEntry): Occurrence =
        Occurrence(at = at, graceUntil = at.plusSeconds(graceSeconds(entry)), timeOfDay = time)

    /**
     * The minutes set for it, else the span of the window, else an hour. With several times the window only runs from
     * the first to the last, the server pulls it there: 08:00 and 20:00 are not on time for twelve hours.
     */
    internal fun graceSeconds(entry: ScheduleEntry): Long {
        if (entry.reminderGraceMinutes != null) return entry.reminderGraceMinutes * 60L
        val startMin = entry.windowStart.hour * 60 + entry.windowStart.minute
        val end = entry.windowEnd?.takeIf { entry.effectiveTimes.distinct().size == 1 } ?: return defaultGraceMinutes * 60L
        var span = end.hour * 60 + end.minute - startMin
        if (span < 0) span += 24 * 60 // past midnight
        if (span == 0) span = defaultGraceMinutes
        return span * 60L
    }
}

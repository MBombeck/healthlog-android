package dev.healthlog.android.screens.measurements

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.designsystem.year
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.primaryValue
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.bucketFirstDay
import dev.healthlog.android.util.localized
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/** One part of the history: the readings of a day, or a week or a month with too many of them as one row. */
internal sealed interface MeasurementSection {
    val items: List<Measurement>

    data class Day(val date: Instant, override val items: List<Measurement>) : MeasurementSection
    data class WeeklySummary(val weekStart: Instant, override val items: List<Measurement>) : MeasurementSection
    data class MonthlySummary(val monthStart: Instant, override val items: List<Measurement>) : MeasurementSection

    val id: String
        get() = when (this) {
            is Day -> "day-$date"
            is WeeklySummary -> "week-$weekStart"
            is MonthlySummary -> "month-$monthStart"
        }
}

/**
 * The calendar of the weeks: the zone the days are counted in, and the day a
 * week begins with. The zone is the account's, as everywhere a reading is
 * entered or listed; iOS 1.8.0 still takes the phone's.
 */
internal data class BucketCalendar(val calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone), val firstDay: DayOfWeek = HLWeekStart.bucketFirstDay()) {
    private fun LocalDate.start(): Instant = atStartOfDay(calendar.timeZone).toInstant()

    fun startOfDay(date: Instant): Instant = calendar.startOfDay(date)
    fun startOfWeek(date: Instant): Instant = calendar.day(date).with(TemporalAdjusters.previousOrSame(firstDay)).start()
    fun startOfMonth(date: Instant): Instant = calendar.day(date).withDayOfMonth(1).start()
    fun startOfYear(date: Instant): Instant = calendar.day(date).withDayOfYear(1).start()

    /** The first week of a year is the one the language counts so; the day it begins with is the account's. */
    fun weekOfYear(date: Instant): Int =
        calendar.day(date).get(WeekFields.of(firstDay, WeekFields.of(Locale.getDefault()).minimalDaysInFirstWeek).weekOfWeekBasedYear())
}

internal object MeasurementBucketing {
    /** More in one week, and the week is one row. */
    const val weeklyThreshold = 5

    /** The same for a month, further back. */
    const val monthlyThreshold = 20

    /** The last 7 days reading by reading, up to 90 days a noisy week as one row, before that a noisy month. The newest first. */
    fun sections(`for`: List<Measurement>, now: Instant = HLClock.now(), calendar: BucketCalendar = BucketCalendar()): List<MeasurementSection> {
        val sorted = `for`.sortedByDescending { it.recordedAt }
        val today = calendar.startOfDay(now)
        val recentCutoff = calendar.calendar.dateByAddingDays(-7, to = today)
        val olderCutoff = calendar.calendar.dateByAddingDays(-90, to = today)
        val (recent, rest) = sorted.partition { it.recordedAt >= recentCutoff }
        val (midRange, older) = rest.partition { it.recordedAt >= olderCutoff }
        return daySections(recent, calendar) + weekRangeSections(midRange, calendar) + monthRangeSections(older, calendar)
    }

    fun daySections(`for`: List<Measurement>, calendar: BucketCalendar): List<MeasurementSection> =
        groupedSorted(`for`) { calendar.startOfDay(it) }.map { (day, items) -> MeasurementSection.Day(day, items) }

    fun weekRangeSections(`for`: List<Measurement>, calendar: BucketCalendar): List<MeasurementSection> =
        groupedSorted(`for`) { calendar.startOfWeek(it) }.flatMap { (weekStart, items) ->
            if (items.size > weeklyThreshold) listOf(MeasurementSection.WeeklySummary(weekStart, items)) else daySections(items, calendar)
        }

    fun monthRangeSections(`for`: List<Measurement>, calendar: BucketCalendar): List<MeasurementSection> =
        groupedSorted(`for`) { calendar.startOfMonth(it) }.flatMap { (monthStart, items) ->
            if (items.size > monthlyThreshold) listOf(MeasurementSection.MonthlySummary(monthStart, items)) else weekRangeSections(items, calendar)
        }

    /** The newest part first; inside it the order of [items] stays. */
    private fun groupedSorted(items: List<Measurement>, by: (Instant) -> Instant): List<Pair<Instant, List<Measurement>>> =
        items.groupBy { by(it.recordedAt) }.toList().sortedByDescending { it.first }

    // MARK: - Labels

    fun dayLabel(date: Instant, now: Instant = HLClock.now(), calendar: Calendar = BucketCalendar().calendar): String {
        namedDay(date, now, calendar)?.let { return it }
        if (calendar.days(from = date, to = now) < 7) return HLDateFormat.weekday(date, calendar = calendar)
        return HLDateFormat.appendingYearIfNeeded(date, "EEEdMMM", relativeTo = now, calendar = calendar)
    }

    private fun namedDay(date: Instant, now: Instant, calendar: Calendar): String? = when (calendar.day(date)) {
        calendar.day(now) -> localized("Today")
        calendar.day(now).minusDays(1) -> localized("Yesterday")
        else -> null
    }

    /** "KW 41", "Week 41". */
    fun weekHeader(start: Instant, calendar: BucketCalendar = BucketCalendar()): String = localized("measurements.weekHeader %lld", calendar.weekOfYear(start))

    fun weekLabel(start: Instant, now: Instant = HLClock.now(), calendar: BucketCalendar = BucketCalendar()): String {
        val thisWeek = calendar.startOfWeek(now)
        return when (start) {
            thisWeek -> localized("This week")
            calendar.calendar.dateByAddingDays(-7, to = thisWeek) -> localized("Last week")
            else -> rangeLabel(start, calendar.calendar.dateByAddingDays(6, to = start), calendar.calendar)
        }
    }

    fun monthHeader(start: Instant, calendar: Calendar = BucketCalendar().calendar): String = HLDateFormat.monthYear(start, calendar = calendar)

    fun monthLabel(start: Instant, now: Instant = HLClock.now(), calendar: BucketCalendar = BucketCalendar()): String {
        val thisMonth = calendar.startOfMonth(now)
        return when (start) {
            thisMonth -> localized("This month")
            calendar.startOfMonth(thisMonth.minusSeconds(1)) -> localized("Last month")
            else -> HLDateFormat.monthYear(start, calendar = calendar.calendar)
        }
    }

    /** "5. Okt. bis 11. Okt.", "Oct 5 to Oct 11" */
    fun rangeLabel(start: Instant, end: Instant, calendar: Calendar = BucketCalendar().calendar): String {
        fun day(date: Instant) = LocaleFormats.current.date(date, "dMMM", Locale.getDefault(), calendar.timeZone)
        return HLNumberFormat.range(day(start), day(end))
    }

    // MARK: - Cards of the history list

    /** Neighbours under the same words share one card. */
    fun groups(sections: List<MeasurementSection>, calendar: BucketCalendar = BucketCalendar()): List<MeasurementListGroup> {
        val result = mutableListOf<MeasurementListGroup>()
        for (section in sections) {
            val header = header(section, calendar)
            val last = result.lastOrNull()
            if (last != null && last.header == header) {
                result[result.lastIndex] = last.copy(sections = last.sections + section)
            } else {
                result += MeasurementListGroup(header, listOf(section))
            }
        }
        return result
    }

    /** Readings stand under their week, weeks under their month, months under their year. */
    fun header(`for`: MeasurementSection, calendar: BucketCalendar): MeasurementListGroup.Header = when (`for`) {
        is MeasurementSection.Day -> MeasurementListGroup.Header.Week(calendar.startOfWeek(`for`.date))
        is MeasurementSection.WeeklySummary -> MeasurementListGroup.Header.Month(calendar.startOfMonth(`for`.weekStart))
        is MeasurementSection.MonthlySummary -> MeasurementListGroup.Header.Year(calendar.startOfYear(`for`.monthStart))
    }

    fun title(of: MeasurementListGroup.Header, now: Instant = HLClock.now(), calendar: BucketCalendar = BucketCalendar()): String = when (of) {
        is MeasurementListGroup.Header.Week -> weekLabel(of.start, now, calendar)
        is MeasurementListGroup.Header.Month -> monthHeader(of.start, calendar.calendar)
        is MeasurementListGroup.Header.Year -> HLDateFormat.year(of.start, calendar = calendar.calendar)
    }

    /** "Heute, 07:30", "Donnerstag, 07:30", "Mo., 2. Nov., 07:30" */
    fun rowTitle(date: Instant, now: Instant = HLClock.now(), calendar: Calendar = BucketCalendar().calendar, defaults: UserDefaults = UserDefaults.standard): String {
        val clock = HLTimeFormat.shortTime(date, HLTimeFormat.current(defaults).formattingLocale, calendar.timeZone)
        return HLRowDetail.joined(listOf(dayLabel(date, now, calendar), clock)).orEmpty()
    }

    /** The title of a row that sums up: the week ("KW 45") or the month. */
    fun summaryTitle(of: MeasurementSection, now: Instant = HLClock.now(), calendar: BucketCalendar = BucketCalendar()): String? = when (of) {
        is MeasurementSection.Day -> null
        is MeasurementSection.WeeklySummary -> weekHeader(of.weekStart, calendar)
        is MeasurementSection.MonthlySummary -> monthLabel(of.monthStart, now, calendar)
    }

    // omitted: shortRowTitle, dMMM: the narrow list beside its detail on an iPad
}

/** One card of the list. A day never gets one of its own: it stands in the title of each row. */
internal data class MeasurementListGroup(val header: Header, val sections: List<MeasurementSection>) {
    sealed interface Header {
        data class Week(val start: Instant) : Header
        data class Month(val start: Instant) : Header
        data class Year(val start: Instant) : Header
    }

    val id: String
        get() = sections.firstOrNull()?.let { "group-${it.id}" } ?: "group-empty"
}

/** The figures of a part. The lower ones only for a blood pressure. */
internal data class SummaryStats(
    val count: Int,
    /** Null for kinds this app cannot name, and only for them: two of them may be two different things in two units. The count stays. */
    val mean: Double?,
    val min: Double?,
    val max: Double?,
    val secondaryMean: Double?,
    val secondaryMin: Double?,
    val secondaryMax: Double?,
) {
    companion object {
        fun compute(items: List<Measurement>): SummaryStats {
            if (items.firstOrNull()?.kind?.isUnknown == true) return SummaryStats(items.size, null, null, null, null, null, null)
            val primaries = items.map { it.primaryValue }
            val secondaries = items.mapNotNull { (it.value as? MeasurementValue.BloodPressure)?.diastolic }
            return SummaryStats(
                count = items.size,
                mean = if (primaries.isEmpty()) 0.0 else primaries.sum() / primaries.size,
                min = primaries.minOrNull() ?: 0.0,
                max = primaries.maxOrNull() ?: 0.0,
                secondaryMean = if (secondaries.isEmpty()) null else secondaries.sum() / secondaries.size,
                secondaryMin = secondaries.minOrNull(),
                secondaryMax = secondaries.maxOrNull(),
            )
        }
    }
}

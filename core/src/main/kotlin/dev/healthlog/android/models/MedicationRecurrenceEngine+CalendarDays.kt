package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant

// `startsOn` and `endsOn` are days, carried as midnight UTC. These turn them
// into days of the account's calendar first and into moments after that.

/** A gregorian calendar on the account's clock. */
internal fun MedicationRecurrenceEngine.profileCalendar(context: MedicationRecurrenceEngine.Context): Calendar = Calendar(context.timeZone)

/**
 * The day a course date names, as its first moment in [calendar]. Read in UTC:
 * in the account's zone midnight UTC is the evening before, west of Greenwich.
 */
internal fun MedicationRecurrenceEngine.courseDay(date: Instant, calendar: Calendar): Instant =
    utcCalendar.day(date).atStartOfDay(calendar.timeZone).toInstant()

/** The first day: the start date, else the day the medication was created on. */
internal fun MedicationRecurrenceEngine.anchorDay(
    context: MedicationRecurrenceEngine.Context,
    calendar: Calendar,
    fallback: Instant,
): Instant {
    if (context.startsOn != null) return courseDay(context.startsOn, calendar = calendar)
    return calendar.startOfDay(context.createdAt ?: fallback)
}

/** The last day, or null for a medication without an end. */
internal fun MedicationRecurrenceEngine.courseEndDay(context: MedicationRecurrenceEngine.Context, calendar: Calendar): Instant? =
    context.endsOn?.let { courseDay(it, calendar = calendar) }

/** The last moment of the last day on the account's clock. */
internal fun MedicationRecurrenceEngine.endOfCourse(context: MedicationRecurrenceEngine.Context): Instant? {
    val calendar = profileCalendar(context)
    val endDay = courseEndDay(context, calendar = calendar) ?: return null
    return calendar.dateByAddingDays(1, to = endDay).addingTimeInterval(-0.001)
}

/** The first moment of the first day, or null without a start date. */
internal fun MedicationRecurrenceEngine.startOfCourse(context: MedicationRecurrenceEngine.Context): Instant? =
    context.startsOn?.let { courseDay(it, calendar = profileCalendar(context)) }

/**
 * Whether a reminder that repeats for ever may stand for the plan: the start
 * day has begun and the last day lies beyond [endHorizon] seconds.
 */
fun MedicationRecurrenceEngine.repeatingRuleFits(
    context: MedicationRecurrenceEngine.Context,
    now: Instant,
    endHorizon: Double,
): Boolean {
    val start = startOfCourse(context)
    if (start != null && start > now) return false
    val end = endOfCourse(context)
    if (end != null && end <= now.addingTimeInterval(endHorizon)) return false
    return true
}

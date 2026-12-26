package dev.healthlog.android.screens.medications

import android.icu.text.DateFormat
import android.icu.text.ListFormatter
import android.icu.util.TimeZone
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.MedicationPlanHistory
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MedicationScheduleRecurrence
import dev.healthlog.android.models.RRULE
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.models.isWhole
import dev.healthlog.android.screens.shared.ClockTimeText
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

/**
 * How often a schedule row doses, in words. Each rhythm by its own name: a
 * monthly injection once read "Daily 08:00" on its page.
 */
object MedicationRhythmText {
    /** The line of one row: its rhythm, then its times. Null for an as-needed row, which has no plan. */
    fun line(entry: ScheduleEntry): String? {
        if (entry.cadence == Cadence.AsNeeded) return null
        val own = own(entry) ?: return MedicationPlanText.line(MedicationSchedule(entries = listOf(entry)))
        val times = ClockTimeText.list(entry.effectiveTimes)
        return if (times.isEmpty()) own else "$own, $times"
    }

    /**
     * The row's rhythm where [MedicationPlanText] has no words for it, the whole
     * rule included where the app's own model keeps only part of it.
     */
    fun own(entry: ScheduleEntry): String? {
        val rule = entry.unreadRule ?: return own(entry.cadence)
        val cycle = if (entry.cadence is Cadence.Cyclic) own(entry.cadence) else null
        return if (cycle == null) words(rule = rule) else "$cycle, ${words(rule = rule)}"
    }

    /** The rhythms [MedicationPlanText] has no words for; null for the daily and the weekly ones, which it says well. */
    fun own(cadence: Cadence): String? = when (cadence) {
        // The plan model beside this one counts to four weeks.
        is Cadence.EveryNWeeks -> if (cadence.interval > 4) weekly(cadence.interval, cadence.days) else null
        is Cadence.Daily, is Cadence.Weekdays, is Cadence.Legacy, is Cadence.OneShot, is Cadence.AsNeeded -> null
        is Cadence.Monthly -> localized("med.plan.rhythm.monthly %lld", cadence.day)
        is Cadence.EveryNMonths -> localized("med.plan.rhythm.everyNMonths %lld %lld", cadence.interval, cadence.day)
        is Cadence.Yearly -> localized("med.plan.rhythm.yearly %@", dayOfYear(month = cadence.month, day = cadence.day))
        is Cadence.Rolling -> localized("med.plan.rhythm.rolling %lld", cadence.intervalDays)
        is Cadence.Cyclic ->
            "${localized("med.plan.rhythm.weeksOn %lld", cadence.weeksOn)}, ${localized("med.plan.rhythm.weeksOff %lld", cadence.weeksOff)}"
    }

    /** A stored rule in words. One this has no words for says so, instead of naming the part it knows. */
    fun words(rule: String): String {
        val props = RRULE.parseProps(rule)
        val custom = localized("med.plan.rhythm.custom")
        val rhythm = words(props - "UNTIL") ?: return custom
        val end = props["UNTIL"] ?: return rhythm
        val day = lastDay(end) ?: return custom
        return localized("med.plan.rhythm.until %@ %@", rhythm, day)
    }

    private fun words(props: Map<String, String>): String? {
        val rule = props.entries.joinToString(";") { "${it.key}=${it.value}" }
        if (RRULE.isWhole(rule)) RRULE.parseCadence(rule)?.let { return own(it) ?: common(it) }
        val interval = (props["INTERVAL"] ?: "1").swiftInt() ?: return null
        val others = props.keys - setOf("FREQ", "INTERVAL")
        return when {
            props["FREQ"] == "DAILY" && others.isEmpty() -> localized("med.plan.rhythm.everyNDays %lld", interval)
            props["FREQ"] == "WEEKLY" && others.isEmpty() -> weekly(interval, emptySet())
            props["FREQ"] == "MONTHLY" && others == setOf("BYMONTHDAY") && interval == 1 -> {
                val days = props["BYMONTHDAY"].orEmpty().splitOmittingEmpty(',').map { it.swiftInt() ?: 0 }
                if (days.isEmpty() || days.any { it !in 1..31 }) return null
                val list = days.toSortedSet().map { localized("med.plan.rhythm.dayOfMonth %lld", it) }
                localized("med.plan.rhythm.monthlyDays %@", ListFormatter.getInstance(Locale.getDefault()).format(list))
            }
            else -> null
        }
    }

    /** The daily and weekly rhythms without their times. */
    private fun common(cadence: Cadence): String? = when (cadence) {
        is Cadence.Daily -> localized("Daily")
        is Cadence.Weekdays -> weekly(1, cadence.days)
        is Cadence.EveryNWeeks -> weekly(cadence.interval, cadence.days)
        else -> null
    }

    private fun weekly(interval: Int, days: Set<Weekday>): String {
        val weeks = if (interval > 1) localized("Every %d weeks", interval) else localized("Weekly")
        return if (days.isEmpty()) weeks else "$weeks ${MedicationPlanText.weekdayLabel(days)}"
    }

    private val utcMoment = Regex("(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})Z")

    /** The day of an `UNTIL=20261231T215959Z`, in the person's zone. */
    private fun lastDay(until: String): String? {
        val parts = utcMoment.matchEntire(until)?.groupValues?.drop(1) ?: return null
        val date = tryOrNull { Instant.parse("${parts[0]}-${parts[1]}-${parts[2]}T${parts[3]}:${parts[4]}:${parts[5]}Z") } ?: return null
        return HLDateFormat.date(date, HLDateFormat.Style.abbreviated)
    }

    private fun dayOfYear(month: Int, day: Int): String {
        // A leap year, so the 29th of February stands. Over the end of a month it runs on, as on iOS.
        val date = LocalDate.of(2000, month.coerceIn(1, 12), 1).plusDays(day - 1L)
        val format = DateFormat.getInstanceForSkeleton("dMMMM", Locale.getDefault()).apply { timeZone = TimeZone.GMT_ZONE }
        return format.format(Date.from(date.atStartOfDay(ZoneOffset.UTC).toInstant()))
    }

    /**
     * How often a row of a closed plan dosed. A rhythm the server could not read
     * arrives with `rhythmUnreadable`; every other field may be null then, just
     * like on a daily one, and "Daily" over an old weekly injection would be
     * wrong. Null where the server says neither.
     */
    fun closed(rhythm: MedicationPlanHistory.Rhythm): String? {
        val custom = localized("med.plan.rhythm.custom")
        if (rhythm.rhythmUnreadable == true) return localized("med.plan.rhythm.unreadable")
        return when (rhythm.scheduleType) {
            "PRN" -> localized("meds.quick.asneeded.header")
            "CYCLIC" -> {
                val on = rhythm.cyclicOnWeeks?.takeIf { it > 0 } ?: return custom
                listOfNotNull(own(Cadence.Cyclic(weeksOn = on, weeksOff = maxOf(0, rhythm.cyclicOffWeeks ?: 0))), calendar(rhythm)).joinToString(", ")
            }
            else -> calendar(rhythm)
        }
    }

    /** The server's order of reading: days after the last dose, then the rule, then the old list of weekdays. */
    private fun calendar(rhythm: MedicationPlanHistory.Rhythm): String? {
        rhythm.rollingIntervalDays?.let { return own(Cadence.Rolling(intervalDays = it)) }
        rhythm.rrule?.let { return words(rule = it) }
        rhythm.daysOfWeek?.let { stored ->
            val parsed = MedicationScheduleRecurrence.parse(stored)
            return weekly(parsed.intervalWeeks, parsed.daysOfWeek.mapNotNull { Weekday.fromRawValue(it) }.toSet())
        }
        return if (rhythm.rhythmUnreadable == false) localized("Daily") else null
    }
}

/** How a closed plan reads in the list of earlier ones. */
object MedicationPlanHistoryText {
    /**
     * One line per row once the server names their rhythms, for two rows can
     * have two; else [times] alone. A medication taken once has times and no
     * rhythm.
     */
    fun plan(revision: MedicationPlanHistory.Revision, oneShot: Boolean): String {
        if (oneShot || revision.entries.none { it.rhythm != null }) return times(revision)
        return revision.entries.sortedBy { it.timesOfDay.minOrNull().orEmpty() }.map { row ->
            val rhythm = row.rhythm?.let(MedicationRhythmText::closed)
            val times = if (row.timesOfDay.isEmpty() && rhythm != null) null else times(revision.copy(entries = listOf(row)))
            listOfNotNull(rhythm, times).joinToString(", ")
        }.distinct().joinToString("\n")
    }

    /** "08:00, 20:00", each time with its own dose where the rows had one. A time two rows shared on different days stands once. */
    fun times(revision: MedicationPlanHistory.Revision): String {
        val parts = revision.entries.flatMap { entry ->
            val dose = entry.dose?.let { MedicationDoseText.shown(it) }
            entry.timesOfDay.map { time -> time to listOfNotNull(ClockTimeText.wire(time), dose).joinToString(" ") }
        }.distinctBy { it.second }
        if (parts.isEmpty()) return localized("med.plan.history.noTimes")
        return parts.sortedBy { it.first }.joinToString(", ") { it.second }
    }

    /** From its first day to the day it was changed. */
    fun span(revision: MedicationPlanHistory.Revision): String {
        val from = HLDateFormat.date(revision.validFrom, HLDateFormat.Style.abbreviated)
        val until = HLDateFormat.date(revision.validUntil, HLDateFormat.Style.abbreviated)
        return if (from == until) from else localized("med.courses.range %@ %@", from, until)
    }
}

// MARK: - From MedicationScheduleRows.swift: the texts of a row, which need the formats of the design system

/** The row's name, or "Schedule N", the web's fallback. */
fun MedicationScheduleRows.title(entry: ScheduleEntry, index: Int): String =
    entry.label ?: localized("med.schedule.row.fallbackLabel", index + 1)

/** The row's rhythm with its times, and its own dose where it has one. */
fun MedicationScheduleRows.detail(entry: ScheduleEntry): String? = HLRowDetail.joined(
    listOfNotNull(
        if (entry.cadence == Cadence.AsNeeded) localized("med.schedule.cadence.kind.asNeeded") else MedicationRhythmText.line(entry),
        entry.dose?.let { MedicationDoseText.shown(it) },
    ),
)

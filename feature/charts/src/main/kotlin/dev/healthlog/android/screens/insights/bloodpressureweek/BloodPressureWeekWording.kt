package dev.healthlog.android.screens.insights.bloodpressureweek

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.completed
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import java.time.Instant

/** The words and figures of the blood pressure week, apart from the views. */
object BloodPressureWeekWording {
    fun part(part: BloodPressureWeek.Part): String = when (part) {
        BloodPressureWeek.Part.morning -> localized("insights.bpTimeOfDay.part.morning")
        BloodPressureWeek.Part.evening -> localized("insights.bpTimeOfDay.part.evening")
    }

    /** What a screen reader says for a dot. */
    fun state(state: BloodPressureWeek.Slot.State): String = when (state) {
        BloodPressureWeek.Slot.State.upcoming -> localized("bpWeek.slot.upcoming")
        BloodPressureWeek.Slot.State.open -> localized("bpWeek.slot.open")
        BloodPressureWeek.Slot.State.one -> localized("bpWeek.slot.one")
        BloodPressureWeek.Slot.State.complete -> localized("bpWeek.slot.complete")
        BloodPressureWeek.Slot.State.missed -> localized("bpWeek.slot.missed")
    }

    /** The line under a reading that does not count, null for one that does. */
    fun reason(reading: BloodPressureWeek.Reading): String? {
        if (reading.counted) return null
        return when (reading.reason) {
            BloodPressureWeek.Reading.Reason.dayOne -> localized("bpWeek.reason.dayOne")
            BloodPressureWeek.Reading.Reason.extra -> localized("bpWeek.reason.extra")
            BloodPressureWeek.Reading.Reason.tooClose -> localized("bpWeek.reason.tooClose")
            BloodPressureWeek.Reading.Reason.outsidePair -> localized("bpWeek.reason.outsidePair")
            BloodPressureWeek.Reading.Reason.cuffless -> localized("bpWeek.reason.cuffless")
            BloodPressureWeek.Reading.Reason.duplicate -> localized("bpWeek.reason.duplicate")
            BloodPressureWeek.Reading.Reason.other -> localized("bpWeek.reason.other")
            null -> localized("bpWeek.reason.waiting")
        }
    }

    /** The day as the calendar of the page names it: "Mi" over the dots, "Mittwoch" over its readings. */
    fun weekday(day: BloodPressureWeek.Day, abbreviated: Boolean): String =
        CalendarDate.localDay(day.day)?.let { HLDateFormat.weekday(it, abbreviated = abbreviated) } ?: day.day

    /** Beside the heading: the day of a running week, its first day before it begins, the span of a finished one. */
    fun position(week: BloodPressureWeek, now: Instant = HLClock.now()): String? {
        val first = week.days.firstOrNull()?.let { CalendarDate.localDay(it.day) } ?: return null
        val last = CalendarDate.localDay(week.days.last().day) ?: return null
        if (week.status == BloodPressureWeek.Status.completed) return HLDateFormat.range(first, last, now = now)
        return week.currentDay?.let { localized("bpWeek.day %lld %lld", it, week.plannedDays) }
            ?: localized("bpWeek.startsOn %@", HLDateFormat.weekday(first))
    }

    /** "128/82" in the chosen unit, null without a mean. */
    fun pair(mean: BloodPressureWeek.Mean, units: UnitPreferences): String? {
        return pair(systolic = mean.systolic ?: return null, diastolic = mean.diastolic ?: return null, units = units)
    }

    fun pair(systolic: Int, diastolic: Int, units: UnitPreferences): String =
        MetricValueFormatter.formatBloodPressure(systolic = systolic.toDouble(), diastolic = diastolic.toDouble(), units = units)

    /** The value for readings at home and the topic with its sources. */
    data class CitedReference(val value: BloodPressureWeek.Reference, val topic: MedicalSourceTopic)

    /** Null while the server names no source the app can open for the value: a target without one is not shown. */
    fun citedReference(reference: BloodPressureWeek.Reference?): CitedReference? {
        val topic = MedicalSourceTopic.HomeBloodPressure
        val cited = reference?.citationId ?: return null
        return CitedReference(reference, topic).takeIf { MedicalSourceCatalog.sources(topic).any { it.id.rawValue == cited } }
    }

    /** One row of dots for a screen reader: "Mittwoch beide Messungen, ...". */
    fun spokenRow(part: BloodPressureWeek.Part, days: List<BloodPressureWeek.Day>): String =
        days.joinToString { "${weekday(it, abbreviated = false)} ${state(it.slot(part).state)}" }

    /** Before four in the morning the day of the server is still the last one. Then the sheet names the day the week starts on. */
    fun startAtNight(first: BloodPressureWeekStart.FirstDay, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): String? {
        if (now.atZone(calendar.timeZone).hour >= dayBegins) return null
        val day = calendar.dateByAddingDays(if (first == BloodPressureWeekStart.FirstDay.today) -1 else 0, to = now)
        return localized("bpWeek.startsOn %@", HLDateFormat.weekday(day, calendar = calendar))
    }

    /** `BloodPressureWeekStart.dayBegins`: a reading before this hour belongs to the day before. */
    const val dayBegins = 4
}

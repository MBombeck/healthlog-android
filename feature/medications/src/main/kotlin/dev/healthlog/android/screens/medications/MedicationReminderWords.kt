package dev.healthlog.android.screens.medications

import android.icu.text.ListFormatter
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationCourseStatus
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.hasEndedCourseNow
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * When the reminders of a medication come, in plain words: the times of its
 * plan, and for the current dose when it is due, overdue and missed, as the
 * server resolved it. Nothing is computed here.
 */
object MedicationReminderWords {
    /** The current dose with the three instants of its window. */
    data class CurrentDose(val targetAt: Instant, val dueAt: Instant?, val overdueSince: Instant?, val missedAfter: Instant?) {
        companion object {
            /** Null when the server names no current dose. */
            fun of(dose: ComplianceCurrentDose?): CurrentDose? {
                val targetAt = dose?.targetAt ?: return null
                return CurrentDose(targetAt, dose.dueAt, dose.overdueSince, dose.missedAfter)
            }
        }
    }

    sealed interface Summary {
        /** The doses are logged by themselves; no reminder is sent. */
        data object AutoRecorded : Summary
        data object RemindersOff : Summary

        /** The times of a day in minutes after midnight, the earliest first. */
        data class Schedule(val times: List<Int>, val current: CurrentDose?) : Summary

        /** Whether there is something to adjust. */
        val offersPhaseConfig: Boolean get() = this != AutoRecorded
    }

    // MARK: - Summary

    /** Null where the section is absent: as needed, a record, paused or ended, no time at all. */
    fun summary(`for`: Medication, currentDose: ComplianceCurrentDose?): Summary? {
        if (`for`.asNeeded || !`for`.tracksIntake || !`for`.active || `for`.hasEndedCourseNow || `for`.courseStatus == MedicationCourseStatus.ended) return null
        val times = slotMinutes(`for`.schedule).distinct().sorted()
        if (times.isEmpty()) return null
        if (`for`.autoMarkTaken == true) return Summary.AutoRecorded
        if (!`for`.notificationsEnabled || `for`.remindersActive == false) return Summary.RemindersOff
        return Summary.Schedule(times, CurrentDose.of(currentDose))
    }

    /** Every time of the plan, in minutes after midnight. */
    fun slotMinutes(of: MedicationSchedule): List<Int> =
        of.entries.filter { it.cadence != Cadence.AsNeeded }.flatMap { entry -> entry.effectiveTimes.map { it.hour * 60 + it.minute } }

    // MARK: - Words

    fun text(
        summary: Summary,
        locale: Locale = HLTimeFormat.current(UserDefaults.standard).formattingLocale,
        timeZone: ZoneId = HLClock.zone(),
    ): String = when (summary) {
        Summary.AutoRecorded -> localized("med.reminders.autoRecorded")
        Summary.RemindersOff -> localized("med.reminders.off")
        is Summary.Schedule -> {
            val list = ListFormatter.getInstance(locale).format(summary.times.map { HLTimeFormat.clock(it, locale) })
            val times = localized(if (summary.times.size == 1) "med.reminders.times.one" else "med.reminders.times.many", list)
            listOfNotNull(times, summary.current?.let { currentSentence(it, locale, timeZone) }).joinToString(" ")
        }
    }

    /** Only with all three instants. */
    fun currentSentence(dose: CurrentDose, locale: Locale, timeZone: ZoneId): String? {
        val due = dose.dueAt ?: return null
        val overdue = dose.overdueSince ?: return null
        val missed = dose.missedAfter ?: return null
        val (target, from, late, last) = listOf(dose.targetAt, due, overdue, missed).map { HLTimeFormat.shortTime(it, locale, timeZone) }
        return localized("med.reminders.current", target, from, late, last)
    }
}

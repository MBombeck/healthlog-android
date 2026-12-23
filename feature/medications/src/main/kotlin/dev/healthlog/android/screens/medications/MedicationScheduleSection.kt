package dev.healthlog.android.screens.medications

import android.icu.text.DateFormatSymbols
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.screens.shared.ClockTimeText
import dev.healthlog.android.util.localized
import java.util.Locale

/** The plan of a medication as text for the head of its page: how often and when, and the windows it is graded against. */
object MedicationPlanText {
    /** Null without times and without days: no plan is said rather than "Daily" about nothing. */
    fun line(schedule: MedicationSchedule): String? {
        val days = schedule.weekdays.orEmpty()
        if (schedule.times.isEmpty() && days.isEmpty()) return null
        val cadence = when {
            schedule.intervalWeeks > 1 -> localized("Every %d weeks", schedule.intervalWeeks)
            days.isNotEmpty() -> localized("Weekly")
            else -> localized("Daily")
        }
        return listOfNotNull(
            cadence,
            weekdayLabel(days).takeIf { days.isNotEmpty() },
            ClockTimeText.list(schedule.times).takeIf { schedule.times.isNotEmpty() },
        ).joinToString(" ")
    }

    /** One per time of day, on one line. */
    fun doseWindows(schedule: MedicationSchedule): String? = HLRowDetail.joined(
        schedule.entries
            .flatMap { it.doseWindows.orEmpty() }
            .distinctBy { it.timeOfDay }
            .map { window ->
                "${ClockTimeText.wire(window.timeOfDay)}: " +
                    localized("med.schedule.dose_window", ClockTimeText.wire(window.start), ClockTimeText.wire(window.end))
            },
    )

    /** One day by its full name, several by the short ones, so the line still fits. */
    private fun weekdayLabel(days: Set<Weekday>): String {
        val width = if (days.size == 1) DateFormatSymbols.WIDE else DateFormatSymbols.ABBREVIATED
        // Sunday is 1 there and 0 on the server.
        val symbols = DateFormatSymbols.getInstance(Locale.getDefault()).getWeekdays(DateFormatSymbols.STANDALONE, width)
        return days.sortedBy { it.rawValue }.joinToString(", ") { symbols[it.rawValue + 1] }
    }
}

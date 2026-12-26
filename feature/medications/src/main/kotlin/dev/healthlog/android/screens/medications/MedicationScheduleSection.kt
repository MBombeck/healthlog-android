package dev.healthlog.android.screens.medications

import android.icu.text.DateFormatSymbols
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MedicationSlotDose
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.screens.shared.ClockTimeText
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.localized
import java.util.Locale

/** The plan of a medication as text for the head of its page: how often and when, and the windows it is graded against. */
object MedicationPlanText {
    /** Null without times and without days: no plan is said rather than "Daily" about nothing. */
    fun line(schedule: MedicationSchedule): String? {
        val entries = schedule.entries
        val first = entries.firstOrNull()
        // Rows with their own rhythm each keep their own line: together they
        // read as if every time came on every day.
        if (first != null && entries.any { it.cadence != first.cadence || it.unreadRule != first.unreadRule }) {
            return entries.mapNotNull(MedicationRhythmText::line).joinToString("\n").ifEmpty { null }
        }
        first?.let(MedicationRhythmText::own)?.let { return "$it, ${ClockTimeText.list(schedule.times)}" }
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

    /** Plans that take different amounts stand on a line each, with how much it is, and so does what is taken as needed. */
    fun line(medication: Medication): String? {
        val asNeeded = MedicationSlotDose.asNeeded(medication)
        val plans = MedicationSlotDose.plans(medication) + asNeeded
        val amounts = plans.map { MedicationSlotDose.of(it, medication) }
        if (asNeeded.isEmpty() && amounts.all { it.isNamed } && amounts.distinct().size < 2) return line(medication.displaySchedule)
        return plans.zip(amounts).mapNotNull { (entry, amount) ->
            // Where the unit is not known the number still is.
            val units = MedicationUnitsPerDose.from(MedicationSlotDose.units(entry, medication)).label
            val text = if (amount.isNamed) amount.text else "${localized("med.form.unitsPerDose.label")} $units"
            val times = if (entry in asNeeded) localized("meds.quick.asneeded.header") else line(MedicationSchedule(entries = listOf(entry)))
            times?.let { if (text.isEmpty()) it else "$it: $text" }
        }.distinct().joinToString("\n").ifEmpty { null }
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

    /** One day by its full name, several by the short ones, so the line still fits. In the order of the person's week: "Sat, Sun" where it starts on Monday. */
    fun weekdayLabel(days: Set<Weekday>, firstWeekday: Int = HLWeekStart.displayFirstWeekday(HLWeekStart.stored() ?: HLWeekStart.auto) ?: 2): String {
        val width = if (days.size == 1) DateFormatSymbols.WIDE else DateFormatSymbols.ABBREVIATED
        // Sunday is 1 there and 0 on the server.
        val symbols = DateFormatSymbols.getInstance(Locale.getDefault()).getWeekdays(DateFormatSymbols.STANDALONE, width)
        val first = firstWeekday - 1
        return days.sortedBy { (it.rawValue - first + 7) % 7 }.joinToString(", ") { symbols[it.rawValue + 1] }
    }
}

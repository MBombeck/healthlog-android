package dev.healthlog.android.screens.workouts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.ActivityCalendarSummary
import dev.healthlog.android.models.WorkoutsSummaryLayout
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.util.Locale
import kotlin.math.abs

/** This month in the measure the person chose, and under it how it stands against their usual one. One row, without a colour. */
@Composable
fun WorkoutsSummarySection(measure: WorkoutsSummaryLayout.Measure, figure: ActivityCalendarSummary.Comparison?) = HLRow(
    WorkoutsSummaryText.title(measure),
    Modifier.testTag("workouts.summary"),
    detail = WorkoutsSummaryText.change(figure?.change),
    value = WorkoutsSummaryText.value(figure?.value),
)

object WorkoutsSummaryText {
    /** The load is the mean of the month. */
    fun title(measure: WorkoutsSummaryLayout.Measure): String = when (measure) {
        WorkoutsSummaryLayout.Measure.steps, WorkoutsSummaryLayout.Measure.unknown -> localized("workouts.summary.measure.steps")
        WorkoutsSummaryLayout.Measure.activeMinutes -> localized("workouts.summary.measure.activeMinutes")
        WorkoutsSummaryLayout.Measure.load -> localized("workouts.summary.measure.loadMean")
    }

    /** As the menu names it. */
    fun choice(measure: WorkoutsSummaryLayout.Measure): String = when (measure) {
        WorkoutsSummaryLayout.Measure.steps, WorkoutsSummaryLayout.Measure.unknown -> localized("workouts.summary.measure.steps")
        WorkoutsSummaryLayout.Measure.activeMinutes -> localized("workouts.summary.measure.activeMinutes")
        WorkoutsSummaryLayout.Measure.load -> localized("workouts.summary.measure.load")
    }

    fun value(value: Double?, locale: Locale = Locale.getDefault()): String =
        if (value == null || !value.isFinite()) HLValueFormat.placeholder else HLNumberFormat.decimal(value.rounded(), fractionDigits = 0, locale = locale)

    /** The share as the server sends it, never worked out from the other figures. */
    fun change(change: Double?, locale: Locale = Locale.getDefault()): String? {
        if (change == null || !change.isFinite()) return null
        val percent = HLNumberFormat.percentValue(ofFraction = abs(change))
        if (percent == 0) return localized("workouts.summary.change.same")
        val text = HLNumberFormat.percent(percent, locale = locale)
        return if (change > 0) localized("workouts.summary.change.above %@", text) else localized("workouts.summary.change.below %@", text)
    }
}
// inlined: This month: the header of the section, in WorkoutsScreen
// inlined: hlFormRowSurface, t_this_month_fd78: the section of WorkoutsScreen it stands in

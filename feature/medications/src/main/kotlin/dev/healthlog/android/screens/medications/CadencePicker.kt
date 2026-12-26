package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLChipRow
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Picker
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.Stepper
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.observedDisplayFirstWeekday

object CadencePicker {
    @Composable
    fun kindLabelKey(kind: CadenceKind): String = stringResource(
        when (kind) {
            CadenceKind.daily -> R.string.med_schedule_cadence_kind_daily
            CadenceKind.weekdays -> R.string.med_schedule_cadence_kind_weekdays
            CadenceKind.everyNWeeks -> R.string.med_schedule_cadence_kind_everynweeks
            CadenceKind.monthly -> R.string.med_schedule_cadence_kind_monthly
            CadenceKind.everyNMonths -> R.string.med_schedule_cadence_kind_everynmonths
            CadenceKind.yearly -> R.string.med_schedule_cadence_kind_yearly
            CadenceKind.rolling -> R.string.med_schedule_cadence_kind_rolling
            CadenceKind.cyclic -> R.string.med_schedule_cadence_kind_cyclic
            CadenceKind.oneShot -> R.string.med_schedule_cadence_kind_oneshot
            CadenceKind.asNeeded -> R.string.med_schedule_cadence_kind_asneeded
        },
    )
}

/**
 * How often a medication is taken: one choice, and the rows that belong to it.
 * The parent owns [kind] and [sub], so what was set for one kind is still there
 * after another was tried. Every element is a row of the form around it.
 */
@Composable
fun CadencePicker(
    kind: CadenceKind,
    onKind: (CadenceKind) -> Unit,
    sub: CadenceSubControls,
    onSub: (CadenceSubControls) -> Unit,
    /** What is offered. One row of several cannot be once or as needed. */
    kinds: List<CadenceKind> = CadenceKind.entries,
) {
    // The weekdays answer "How often" and share its row, so no gap opens between question and answer.
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Picker(stringResource(R.string.med_schedule_cadence_label), kinds, kind, onKind, { CadencePicker.kindLabelKey(it) })
        if (kind == CadenceKind.weekdays) CadenceWeekdayChips(sub.weekdays) { onSub(sub.copy(weekdays = it)) }
    }
    subControls(kind, sub, onSub)
}

@Composable
private fun subControls(kind: CadenceKind, sub: CadenceSubControls, onSub: (CadenceSubControls) -> Unit) {
    val weeks = stringResource(R.string.med_schedule_cadence_intervalweeks_suffix)
    when (kind) {
        CadenceKind.daily, CadenceKind.weekdays -> Unit
        CadenceKind.everyNWeeks -> {
            HLIntStepperRow(stringResource(R.string.med_schedule_cadence_intervalweeks_label), sub.intervalWeeks, { onSub(sub.copy(intervalWeeks = it)) }, 1..52, weeks)
            CadenceWeekdayChips(sub.weekdays) { onSub(sub.copy(weekdays = it)) }
        }
        CadenceKind.monthly -> dayOfMonth(sub, onSub)
        CadenceKind.everyNMonths -> {
            HLIntStepperRow(
                stringResource(R.string.med_schedule_cadence_intervalmonths_label), sub.intervalMonths, { onSub(sub.copy(intervalMonths = it)) }, 1..12,
                stringResource(R.string.med_schedule_cadence_intervalmonths_suffix),
            )
            dayOfMonth(sub, onSub)
        }
        CadenceKind.yearly -> DatePicker(sub.yearlyDate, { onSub(sub.copy(yearlyDate = it)) }, displayedComponents = setOf(DatePickerComponent.date)) {
            HLRowTitle(stringResource(R.string.med_schedule_cadence_yearly_date_label))
        }
        CadenceKind.rolling -> {
            HLIntStepperRow(
                stringResource(R.string.med_schedule_cadence_rollingdays_label), sub.rollingDays, { onSub(sub.copy(rollingDays = it)) }, 1..365,
                stringResource(R.string.med_schedule_cadence_rollingdays_suffix),
            )
            // One line: it says that the days count from the last intake.
            Text(localizedString("med.schedule.cadence.rolling.preview %lld", sub.rollingDays), HLTextRole.footnote)
        }
        CadenceKind.cyclic -> {
            HLIntStepperRow(stringResource(R.string.med_schedule_cadence_cycle_weekson_label), sub.cyclicOnWeeks, { onSub(sub.copy(cyclicOnWeeks = it)) }, 1..52, weeks)
            HLIntStepperRow(stringResource(R.string.med_schedule_cadence_cycle_weeksoff_label), sub.cyclicOffWeeks, { onSub(sub.copy(cyclicOffWeeks = it)) }, 0..52, weeks)
            // The cycle counts from the start of the course, which has its own row below.
            Text(stringResource(R.string.med_schedule_cadence_cyclic_explainer), HLTextRole.rowSubtitle)
        }
        // Its own name says it.
        CadenceKind.oneShot -> Unit
        CadenceKind.asNeeded -> Text(stringResource(R.string.med_schedule_cadence_asneeded_explainer), HLTextRole.rowSubtitle)
    }
}

@Composable
private fun dayOfMonth(sub: CadenceSubControls, onSub: (CadenceSubControls) -> Unit) =
    HLIntStepperRow(stringResource(R.string.med_schedule_cadence_dayofmonth_label), sub.dayOfMonth, { onSub(sub.copy(dayOfMonth = it)) }, 1..31, null)

object CadenceWeekdayChips {
    /** Monday first, in every language. */
    val order: List<Weekday> = listOf(Weekday.mon, Weekday.tue, Weekday.wed, Weekday.thu, Weekday.fri, Weekday.sat, Weekday.sun)

    /** As the account begins its week. Only the row moves, the chosen days stay as they are. */
    fun order(firstWeekday: Int): List<Weekday> = HLWeekStart.weekdayOrder(first = firstWeekday).mapNotNull { Weekday.fromRawValue(it - 1) }

    /** The days after a tap. The last one stays, the server needs at least one. */
    fun toggled(selection: Set<Weekday>, day: Weekday): Set<Weekday> = when {
        day !in selection -> selection + day
        selection.size > 1 -> selection - day
        else -> selection
    }

    @Composable
    fun shortKey(day: Weekday): String = stringResource(
        when (day) {
            Weekday.mon -> R.string.med_schedule_weekday_short_mon
            Weekday.tue -> R.string.med_schedule_weekday_short_tue
            Weekday.wed -> R.string.med_schedule_weekday_short_wed
            Weekday.thu -> R.string.med_schedule_weekday_short_thu
            Weekday.fri -> R.string.med_schedule_weekday_short_fri
            Weekday.sat -> R.string.med_schedule_weekday_short_sat
            Weekday.sun -> R.string.med_schedule_weekday_short_sun
        },
    )

    @Composable
    fun longKey(day: Weekday): String = stringResource(
        when (day) {
            Weekday.mon -> R.string.med_schedule_weekday_long_mon
            Weekday.tue -> R.string.med_schedule_weekday_long_tue
            Weekday.wed -> R.string.med_schedule_weekday_long_wed
            Weekday.thu -> R.string.med_schedule_weekday_long_thu
            Weekday.fri -> R.string.med_schedule_weekday_long_fri
            Weekday.sat -> R.string.med_schedule_weekday_long_sat
            Weekday.sun -> R.string.med_schedule_weekday_long_sun
        },
    )
}

/** The seven days on one line. A screen reader hears the whole word. */
@Composable
fun CadenceWeekdayChips(selection: Set<Weekday>, onChange: (Set<Weekday>) -> Unit) {
    val group = stringResource(R.string.med_schedule_weekday_group_label)
    HLChipRow(Modifier.semantics { contentDescription = group }) {
        for (day in CadenceWeekdayChips.order(firstWeekday = HLWeekStart.observedDisplayFirstWeekday(fallback = 2))) {
            HLChip(CadenceWeekdayChips.shortKey(day), day in selection, spokenTitle = CadenceWeekdayChips.longKey(day)) {
                onChange(CadenceWeekdayChips.toggled(selection, day))
            }
        }
    }
}

/** A whole number with its title, its unit if it has one, and minus and plus. */
@Composable
fun HLIntStepperRow(titleKey: String, value: Int, onChange: (Int) -> Unit, range: IntRange, unitKey: String?) = Stepper(value, range, onChange) {
    val number = HLNumberFormat.decimal(value.toDouble(), 0, LocalConfiguration.current.locales[0])
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        HLRowTitle(titleKey, Modifier.weight(1f))
        Text(
            if (unitKey == null) number else "$number $unitKey",
            font = HLTextRole.factLabel.font.monospacedDigit(),
            foregroundStyle = HLTextRole.factLabel.color,
        )
    }
}

package dev.healthlog.android.screens.personalsettings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.fromRawValue

/** The units of the account and of this device. Each takes effect at once. */
@Composable
internal fun UnitsSection(settings: SettingsStore) = Section(header = { HLSectionHeader(localizedString("Units")) }) {
    HLAdaptiveSegmentedPicker(
        localizedString("settings.unitSystem.title"), HLUnitPreference.entries, settings.unitPreference, { Task { settings.setUnitPreference(it) } },
        { it.label }, Modifier.testTag("settings.units.systemPicker"),
    )
    HLFormPicker(localizedString("Weight"), settings.weightUnit, { settings.weightUnit = it }, WeightUnit.entries, Modifier.testTag("settings.units.weightPicker")) { it.unitSuffix }
    HLFormPicker(
        localizedString("Blood pressure"), settings.bloodPressureUnit, { settings.bloodPressureUnit = it }, BloodPressureUnit.entries,
        Modifier.testTag("settings.units.bloodPressurePicker"),
    ) { it.unitSuffix }
    HLFormPicker(
        localizedString("Blood glucose"), settings.glucoseUnit, { Task { settings.setGlucoseUnit(it) } }, GlucoseUnit.entries, Modifier.testTag("settings.units.glucosePicker"),
    ) { it.unitSuffix }
}

/** How a time and a date are written, and on which day a week begins. */
@Composable
internal fun FormatsSection(settings: SettingsStore) = Section(header = { HLSectionHeader(localizedString("profile.formats.header")) }) {
    HLFormPicker(
        localizedString("settings.time_format.title"), settings.timeFormat, { Task { settings.setTimeFormat(it) } }, HLTimeFormat.entries,
        Modifier.testTag("editProfile.timeFormatPicker"),
    ) { it.label }
    val dateFormat = HLDateFormat.entries.fromRawValue(settings.profile?.shownDateFormat) ?: HLDateFormat.auto
    HLFormPicker(
        localizedString("settings.date_format.title"), dateFormat,
        { Task { settings.setDateFormat(it.rawValue) } }, HLDateFormat.choices(dateFormat), Modifier.testTag("editProfile.dateFormatPicker"),
    ) { it.label }
    // Only a server that knows the setting gets the row.
    HLWeekStart.stored(`in` = HLWeekStart.observed.value)?.let { weekStart ->
        HLFormPicker(
            localizedString("settings.week_start.title"), weekStart, { Task { settings.setWeekStart(it) } }, HLWeekStart.entries,
            Modifier.testTag("editProfile.weekStartPicker"),
        ) { it.label }
    }
}

// inlined: timeFormatBinding, dateFormatBinding, weekStartBinding, glucoseUnitBinding, unitSystemBinding, bindable, unitRow, LabeledContent, HLRowTitle: HLFormPicker takes the value and the change

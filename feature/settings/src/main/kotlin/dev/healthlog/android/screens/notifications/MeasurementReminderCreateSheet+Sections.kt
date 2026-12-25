package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Stepper
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.catalog
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.screens.shared.ClockTimeText

@Composable
internal fun MeasurementReminderCreateState.LabelSection() = Section(header = { HLSectionHeader(localizedString("reminders.create.label.header")) }) {
    TextField(
        localizedString("reminders.create.label.placeholder"), label, { label = it }, Modifier.fillMaxWidth().testTag("MeasurementReminderCreateSheet.label"),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    )
}

@Composable
internal fun MeasurementReminderCreateState.TypeSection() = Section(footer = { Text(localizedString("reminders.create.type.footer")) }) {
    HLFormPicker(
        localizedString("reminders.create.type.label"), selectedType, { selectedType = it }, listOf<String?>(null) + MeasurementReminderType.catalog.map { it.wire },
        Modifier.testTag("MeasurementReminderCreateSheet.type"),
    ) { typeLabel(it) }
}

/** A type this app cannot offer is called free text, as nothing here settles it. */
@Composable
private fun typeLabel(wire: String?): String = MeasurementReminderType.catalog.firstOrNull { it.wire == wire }?.label ?: localizedString("reminders.create.type.freeText")

@Composable
internal fun MeasurementReminderCreateState.CadenceSection() {
    val isRule = cadenceMode == ReminderCadenceMode.rrule
    val isCustom = rrulePreset == RRulePreset.custom
    Section(
        footer = {
            if (isRule) {
                HLLinkButton(localizedString("Advanced"), Modifier.testTag("MeasurementReminderCreateSheet.advanced"), isExpanded = isCustom, action = ::toggleAdvanced)
            }
        },
    ) {
        HLAdaptiveSegmentedPicker(
            localizedString("reminders.create.cadence.label"), ReminderCadenceMode.entries, cadenceMode, { cadenceMode = it },
            { localizedString("reminders.create.cadence.${it.name}") }, Modifier.testTag("MeasurementReminderCreateSheet.cadenceMode"),
        )
        if (isRule) {
            HLFormPicker(
                localizedString("reminders.create.rrule.preset.label"), rrulePreset, { rrulePreset = it }, if (isCustom) RRulePreset.entries else RRulePreset.standardCases,
                Modifier.testTag("MeasurementReminderCreateSheet.rrulePreset"),
            ) { localizedString(it.labelKey) }
        } else {
            IntervalStepper()
        }
    }
    if (isRule && isCustom) CustomRuleSection()
}

@Composable
private fun MeasurementReminderCreateState.IntervalStepper() {
    val title = localizedString("reminders.create.interval.label")
    val value = localizedString("reminders.schedule.everyNDays", intervalDays)
    Stepper(intervalDays, 1..3650, { intervalDays = it }, Modifier.testTag("MeasurementReminderCreateSheet.interval")) {
        if (LocalDynamicTypeSize.current.isAccessibilitySize) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                HLRowTitle(title)
                Text(value, foregroundStyle = HLText.secondary)
            }
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                HLRowTitle(title, Modifier.weight(1f))
                Text(value, foregroundStyle = HLText.secondary)
            }
        }
    }
}

@Composable
private fun MeasurementReminderCreateState.CustomRuleSection() = Section(
    header = { HLSectionHeader(localizedString("reminders.create.rrule.custom")) },
    footer = { Text(localizedString("reminders.create.rrule.custom.help")) },
) {
    TextField(
        localizedString("reminders.create.rrule.customPlaceholder"), customRrule, { customRrule = it },
        Modifier.fillMaxWidth().testTag("MeasurementReminderCreateSheet.customRrule"),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
    if (customRrule.isNotBlank() && !rruleIsValid) {
        Text(localizedString("reminders.create.rrule.invalid"), HLTextRole.rowStatus, Modifier.testTag("MeasurementReminderCreateSheet.rruleInvalid"), status = HLColor.statusBad)
    }
}

@Composable
internal fun MeasurementReminderCreateState.AnchorSection() = Section {
    Toggle(useAnchorDate, { useAnchorDate = it }, Modifier.testTag("MeasurementReminderCreateSheet.anchorToggle")) { HLRowTitle(localizedString("reminders.create.anchor.toggle")) }
    if (useAnchorDate) {
        DatePicker(anchorDate, { anchorDate = it }, Modifier.testTag("MeasurementReminderCreateSheet.anchorDate"), setOf(DatePickerComponent.date)) {
            HLRowTitle(localizedString("reminders.create.anchor.label"))
        }
    }
}

@Composable
internal fun MeasurementReminderCreateState.NotifyHourSection() = Section {
    HLFormPicker(
        localizedString("reminders.create.notifyHour.label"), notifyHour, { notifyHour = it }, (0..23).toList(), Modifier.testTag("MeasurementReminderCreateSheet.notifyHour"),
    ) { ClockTimeText.text(hour = it) }
}

@Composable
internal fun MeasurementReminderCreateState.LocationSection() = Section(header = { HLSectionHeader(localizedString("reminders.create.location.label")) }) {
    TextField(localizedString("reminders.create.location.placeholder"), location, { location = it }, Modifier.fillMaxWidth().testTag("MeasurementReminderCreateSheet.location"))
}

@Composable
internal fun MeasurementReminderCreateState.EnabledSection() = Section {
    Toggle(enabled, { enabled = it }, Modifier.testTag("MeasurementReminderCreateSheet.enabled")) { HLRowTitle(localizedString("reminders.create.enabled.label")) }
}

// inlined: rrulePresetPicker, presetSelection, advancedRuleToggle, intervalValue: CadenceSection
// inlined: easeInOut 0.25: the form moves its rows itself, and not at all where motion is reduced

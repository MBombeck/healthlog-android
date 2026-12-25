package dev.healthlog.android.screens.insights.bloodpressureweek

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.UserDefaults

/** Starts a week of blood pressure at home: the first day and the two reminders. */
@Composable
fun BloodPressureWeekStartSheet(onStart: suspend (BloodPressureWeekStart, IdempotencyKey) -> BloodPressureWeekStartResult) {
    var draft by remember { mutableStateOf(BloodPressureWeekStart()) }
    // One key for one try. A change makes another try of it.
    var idempotencyKey by remember { mutableStateOf(IdempotencyKey()) }
    var hasFailed by remember { mutableStateOf(false) }
    val change = { next: BloodPressureWeekStart ->
        if (next != draft) {
            draft = next
            idempotencyKey = IdempotencyKey()
            hasFailed = false
        }
    }
    HLSheetScaffold(
        localizedString("bpWeek.title"),
        size = HLSheetSize.Form,
        action = HLSheetAction.confirm(localizedString("bpWeek.start")) {
            hasFailed = false
            val result = onStart(draft, idempotencyKey)
            if (result == BloodPressureWeekStartResult.refused) idempotencyKey = IdempotencyKey()
            hasFailed = result != BloodPressureWeekStartResult.runs
            !hasFailed
        },
    ) {
        HLForm(Modifier.testTag("bpWeek.startSheet")) {
            Section(
                header = { HLSectionHeader(localizedString("bpWeek.firstDay")) },
                footer = {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                        BloodPressureWeekWording.startAtNight(draft.startDay)?.let { Text(it) }
                        Text(localizedString("bpWeek.instruction"))
                    }
                },
            ) {
                HLAdaptiveSegmentedPicker(
                    localizedString("bpWeek.firstDay"),
                    options = BloodPressureWeekStart.FirstDay.entries,
                    selection = draft.startDay,
                    onSelect = { change(draft.copy(startDay = it)) },
                    label = { localizedString(if (it == BloodPressureWeekStart.FirstDay.today) "Today" else "bpWeek.tomorrow") },
                    modifier = Modifier.testTag("bpWeek.firstDay"),
                )
            }
            Section(footer = { Text(localizedString("bpWeek.beforeTablets")) }) {
                HLSettingsToggleRow(localizedString("bpWeek.reminders"), description = null, isOn = draft.reminders, onChange = { change(draft.copy(reminders = it)) }, accessibilityID = "bpWeek.reminders")
                if (draft.reminders) {
                    HLFormPicker(
                        localizedString("insights.bpTimeOfDay.part.morning"), draft.morningHour, { change(draft.copy(morningHour = it)) }, BloodPressureWeekStart.morningHours,
                    ) { hour(it) }
                    HLFormPicker(
                        localizedString("insights.bpTimeOfDay.part.evening"), draft.eveningHour, { change(draft.copy(eveningHour = it)) }, BloodPressureWeekStart.eveningHours,
                    ) { hour(it) }
                }
            }
            if (hasFailed) Section { HLFormErrorText(localizedString("Save failed. Please try again.")) }
        }
    }
}

private fun hour(hour: Int): String = HLTimeFormat.clock(minutesAfterMidnight = hour * 60, defaults = UserDefaults.standard)
// inlined: daySection, reminderSection, start: inside the sheet
// inlined: hlFormSheetHeight: HLSheetSize.Form
// omitted: hlFormSheetHeight: the sheet takes the height of its content

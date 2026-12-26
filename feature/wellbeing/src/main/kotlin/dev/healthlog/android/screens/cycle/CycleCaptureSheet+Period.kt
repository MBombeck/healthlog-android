package dev.healthlog.android.screens.cycle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.cycle.CycleCaptureDayContext
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.util.ProfileDay

/** The day, where it stands in the cycle, and whether a period begins or ends on it. */
@Composable
internal fun CycleCapturePeriodSection(state: CycleCaptureSheetState) {
    val store = state.store
    val context = CycleCaptureDayContext.of(date = CycleCaptureSheet.dayKey(state.date), days = store.calendar?.days.orEmpty())
    // Opened from the picker the calendar may not be here yet.
    LaunchedEffect(Unit) { if (store.calendar == null) store.load() }
    // A calendar that arrives later can take the end away again.
    OnChange(context.offersPeriodEnd) { _, offers -> if (!offers && state.periodAction == CyclePeriodAction.end) state.periodAction = null }
    Section(header = { HLSectionHeader(localizedString("cycle.capture.period.header")) }) {
        DatePicker(state.date, { state.onDate(it) }, displayedComponents = setOf(DatePickerComponent.date), zone = ProfileDay.timeZone) { HLRowTitle(localizedString("cycle.capture.date")) }
        context.cycleDay?.let { Text(localizedString("cycle.home.center.cycleDay", it), HLTextRole.factLabel) }
        Disabled(state.isSaving || !state.dayLoad.canEdit) {
            HLAdaptiveSegmentedPicker(
                localizedString("cycle.capture.period.header"),
                listOfNotNull(CyclePeriodChoice.none, CyclePeriodChoice.start, CyclePeriodChoice.end.takeIf { context.offersPeriodEnd }),
                CyclePeriodChoice.entries.first { it.action == state.periodAction },
                { state.periodAction = it.action },
                { localizedString(it.title) },
            )
        }
    }
}

/** A choice of the picker; Swift tags the segments with an optional action. */
private enum class CyclePeriodChoice(val action: CyclePeriodAction?, val title: String) {
    none(null, "cycle.capture.period.none"),
    start(CyclePeriodAction.start, "cycle.capture.period.start"),
    end(CyclePeriodAction.end, "cycle.capture.period.end"),
}

// inlined: isLocked: Disabled around the picker

package dev.healthlog.android.screens.custommetrics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryPatch
import dev.healthlog.android.models.custommetrics.CustomMetricFormat
import dev.healthlog.android.models.custommetrics.CustomMetricValidation
import dev.healthlog.android.models.custommetrics.targetBandDescription
import dev.healthlog.android.models.entryValue
import dev.healthlog.android.screens.labs.LabsDateFormat
import dev.healthlog.android.stores.CustomMetricsStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.iso8601Fractional
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId

/** The `@State` of the form. */
internal class CustomMetricEntryState(private val store: CustomMetricsStore, val metric: CustomMetricDTO, private val existing: CustomMetricEntryDTO?) {
    private val now: Instant = HLClock.now()
    private val initialValueText = existing?.value?.let { CustomMetricFormat.number(it, metric.decimals) }.orEmpty()
    private val initialMeasuredAt: Instant = existing?.let { LabsDateFormat.parse(it.measuredAt) } ?: now

    var valueText by mutableStateOf(initialValueText)
    var measuredAt: Instant by mutableStateOf(initialMeasuredAt)
    var note by mutableStateOf(existing?.note.orEmpty())
    var inlineError: String? by mutableStateOf(null)
        private set

    /** Nothing is measured in the future; a value that says so already keeps its time. */
    val measuredAtBound: Instant = maxOf(now, initialMeasuredAt)

    /** The zone of the account when the form opened. One that changes meanwhile moves neither its text nor its time. */
    val timeZone: ZoneId = ProfileDay.timeZone

    /** The moment that is being corrected, null for a new value. */
    val storedMeasuredAt: Instant? = initialMeasuredAt.takeIf { existing != null }

    val isEditing: Boolean get() = existing != null

    /** A stored value means the unit it was logged with, a new one gets that of the metric. */
    val unit: String get() = existing?.unit ?: metric.unit

    /** The field shows the decimals of the metric, 7.5 as "8" where there are none. Untouched, the stored number stays. */
    val value: Double? get() = RecordedNumber.entryValue(valueText, initialValueText, existing?.value, LocaleDecimalParser.parse(valueText))
    val canSave: Boolean get() = value != null
    val isDirty: Boolean get() = valueText != initialValueText || note != existing?.note.orEmpty() || measuredAt != initialMeasuredAt

    /** True closes the sheet. */
    suspend fun save(): Boolean {
        val value = value ?: return false
        inlineError = null
        val trimmed = note.trim()
        if (trimmed.characterCount > CustomMetricValidation.noteMaxLength) {
            inlineError = localized("customMetric.validation.noteTooLong")
            return false
        }
        // The very text of the server while nobody moved it.
        val at = existing?.measuredAt?.takeIf { measuredAt == initialMeasuredAt && LabsDateFormat.parse(it) != null } ?: iso8601Fractional(measuredAt)
        val saved = if (existing == null) {
            store.createEntry(metric.id, CustomMetricEntryCreate(value, at, trimmed.ifEmpty { null }))
        } else {
            store.updateEntry(metric.id, existing.id, CustomMetricEntryPatch.fullEdit(value, at, trimmed.ifEmpty { null }))
        }
        if (!saved) inlineError = store.lastError ?: localized("customMetric.save.failed")
        return saved
    }
}

/** Logs a value of an own metric, or corrects the one in [existing]. The unit is shown and not asked: the server writes it to the value. */
@Composable
fun CustomMetricEntrySheet(store: CustomMetricsStore, metric: CustomMetricDTO, existing: CustomMetricEntryDTO? = null) {
    CustomMetricEntrySheet(remember(metric.id, existing?.id) { CustomMetricEntryState(store, metric, existing) })
}

@Composable
internal fun CustomMetricEntrySheet(state: CustomMetricEntryState) {
    HLSheetScaffold(
        localizedString(if (state.isEditing) "customMetric.entry.edit.title" else "customMetric.entry.add.title"),
        action = if (state.isEditing) HLSheetAction.save(state.canSave) { state.save() } else HLSheetAction.add(state.canSave) { state.save() },
        isDirty = state.isDirty,
    ) { state.Content() }
}

@Composable
private fun CustomMetricEntryState.Content() = HLForm {
    val focus = remember { FocusRequester() }
    Section(
        header = { HLSectionHeader(localizedString("customMetric.entry.value.section")) },
        footer = metric.targetBandDescription?.let { { Text(localizedString("customMetric.entry.target.hint %@", it)) } },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            TextField(
                localizedString("customMetric.entry.value"), valueText, { valueText = it }, Modifier.weight(1f).focusRequester(focus).testTag("customMetric.entry.value"),
                keyboardOptions = signedNumber,
            )
            if (unit.isNotEmpty()) Text(unit, HLTextRole.factLabel)
        }
    }
    Section(header = { HLSectionHeader(localizedString("customMetric.entry.measuredAt.section")) }) {
        DatePicker(
            measuredAt, { measuredAt = it }, Modifier.testTag("customMetric.entry.measuredAt.picker"), latest = measuredAtBound, zone = timeZone, stored = storedMeasuredAt,
        ) { HLRowTitle(localizedString("customMetric.entry.measuredAt.label")) }
    }
    Section(header = { HLSectionHeader(localizedString("customMetric.entry.note.section")) }) {
        TextField(localizedString("customMetric.entry.note"), note, { note = it }, Modifier.testTag("customMetric.entry.note"), growsVertically = true, minLines = 2, maxLines = 5)
    }
    inlineError?.let { Section { HLFormErrorText(it) } }
    HlFocusOnSettle(focus)
}

// inlined: initialValueText, parsedValue, unitForDisplay: initialValueText, value and unit of the state
// inlined: isSaving: HLSheetActionRunner runs one save at a time
// inlined: focusedField, Field: HlFocusOnSettle

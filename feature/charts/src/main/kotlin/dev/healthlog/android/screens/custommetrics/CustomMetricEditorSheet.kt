package dev.healthlog.android.screens.custommetrics

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricPatch
import dev.healthlog.android.models.custommetrics.CustomMetricValidation
import dev.healthlog.android.models.entryText
import dev.healthlog.android.stores.CustomMetricsStore
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.localized
import java.util.Locale

/** The `@State` of the form. */
internal class CustomMetricEditorState(private val store: CustomMetricsStore, private val existing: CustomMetricDTO?) {
    /** The fields as they are typed. Equal to those the sheet opened with, nothing was changed. */
    data class Fields(
        val name: String = "",
        val unit: String = "",
        val targetLow: String = "",
        val targetHigh: String = "",
        val decimals: String = "",
        val description: String = "",
        /** Off until the person says yes. */
        val correlationEnabled: Boolean = false,
    )

    private val initial = existing?.let {
        Fields(
            it.name, it.unit, CustomMetricEditorSheet.initialText(it.targetLow), CustomMetricEditorSheet.initialText(it.targetHigh), it.decimals?.toString().orEmpty(),
            it.description.orEmpty(), it.correlationEnabled,
        )
    } ?: Fields()
    var fields by mutableStateOf(initial)
    var inlineError: String? by mutableStateOf(null)
        private set
    val isEditing: Boolean get() = existing != null
    val canSave: Boolean get() = fields.name.isNotBlank() && fields.unit.isNotBlank()
    val isDirty: Boolean get() = fields != initial

    /** True closes the sheet. */
    suspend fun save(): Boolean {
        inlineError = null
        val name = fields.name.trim()
        val unit = fields.unit.trim()
        val description = fields.description.trim().ifEmpty { null }
        val decimals = fields.decimals.trim().toIntOrNull()
        // A bound nobody touched stays the stored number to its last digit.
        fun bound(text: String, initialText: String, stored: Double?) = if (stored != null && text == initialText) stored else LocaleDecimalParser.parse(text)
        val low = bound(fields.targetLow, initial.targetLow, existing?.targetLow)
        val high = bound(fields.targetHigh, initial.targetHigh, existing?.targetHigh)
        inlineError = CustomMetricEditorSheet.unreadableInput(fields.targetLow, fields.targetHigh, fields.decimals)?.let { localized(it) }
            ?: CustomMetricValidation.validate(name, unit, low, high, decimals, description)?.let { localized(CustomMetricEditorSheet.message(`for` = it)) }
        if (inlineError != null) return false
        val saved = if (existing == null) {
            store.createMetric(CustomMetricCreate(name, unit, low, high, decimals, description, fields.correlationEnabled))
        } else {
            // Every field is on the sheet, so an empty one was emptied.
            store.updateMetric(existing.id, CustomMetricPatch.fullEdit(name, unit, low, high, decimals, description, fields.correlationEnabled))
        }
        if (!saved) inlineError = if (store.lastErrorWasDuplicateName) localized("customMetric.duplicate.error") else store.lastError ?: localized("customMetric.save.failed")
        return saved
    }
}

object CustomMetricEditorSheet {
    /** With every digit the server holds: a field nobody touched reads back as the stored value. */
    fun initialText(value: Double?): String = RecordedNumber.entryText(value)

    /** The key of what to say about a field that holds a text but no number: saved as "none" it would clear a value without a word. */
    fun unreadableInput(targetLowText: String, targetHighText: String, decimalsText: String, locale: Locale = Locale.getDefault()): String? = when {
        listOf(targetLowText, targetHighText).any { it.isNotBlank() && LocaleDecimalParser.parse(it.trim(), locale) == null } -> "customMetric.validation.targetNotNumber"
        decimalsText.isNotBlank() && decimalsText.trim().toIntOrNull() == null -> "customMetric.validation.decimals"
        else -> null
    }

    internal fun message(`for`: CustomMetricValidation.Failure): String = when (`for`) {
        CustomMetricValidation.Failure.nameEmpty -> "customMetric.validation.nameEmpty"
        CustomMetricValidation.Failure.nameTooLong -> "customMetric.validation.nameTooLong"
        CustomMetricValidation.Failure.unitEmpty -> "customMetric.validation.unitEmpty"
        CustomMetricValidation.Failure.unitTooLong -> "customMetric.validation.unitTooLong"
        CustomMetricValidation.Failure.descriptionTooLong -> "customMetric.validation.descriptionTooLong"
        CustomMetricValidation.Failure.decimalsOutOfRange -> "customMetric.validation.decimals"
        CustomMetricValidation.Failure.invertedTargetBand -> "customMetric.validation.invertedBand"
    }
}

/** Defines a metric, or changes the one in [existing]. Name and unit are needed, the rest is not. */
@Composable
fun CustomMetricEditorSheet(store: CustomMetricsStore, existing: CustomMetricDTO?) {
    val state = remember(existing?.id) { CustomMetricEditorState(store, existing) }
    HLSheetScaffold(
        localizedString(if (state.isEditing) "customMetric.edit.title" else "customMetric.add.title"),
        action = if (state.isEditing) HLSheetAction.save(state.canSave) { state.save() } else HLSheetAction.add(state.canSave) { state.save() },
        isDirty = state.isDirty,
    ) { state.Content() }
}

/** `.numbersAndPunctuation`: a bound can be negative, which the keyboard for decimals cannot type everywhere. */
internal val signedNumber = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next)

@Composable
private fun CustomMetricEditorState.Content() = HLForm {
    val focus = remember { FocusRequester() }
    val next = KeyboardOptions(imeAction = ImeAction.Next)
    Section(header = { HLSectionHeader(localizedString("customMetric.editor.identity")) }) {
        TextField(localizedString("customMetric.editor.name"), fields.name, { fields = fields.copy(name = it) }, Modifier.focusRequester(focus).testTag("customMetric.editor.name"), keyboardOptions = next)
        TextField(localizedString("customMetric.editor.unit"), fields.unit, { fields = fields.copy(unit = it) }, Modifier.testTag("customMetric.editor.unit"), keyboardOptions = next)
    }
    Section(header = { HLSectionHeader(localizedString("customMetric.editor.target")) }) {
        TextField(localizedString("customMetric.editor.targetLow"), fields.targetLow, { fields = fields.copy(targetLow = it) }, Modifier.testTag("customMetric.editor.targetLow"), keyboardOptions = signedNumber)
        TextField(localizedString("customMetric.editor.targetHigh"), fields.targetHigh, { fields = fields.copy(targetHigh = it) }, Modifier.testTag("customMetric.editor.targetHigh"), keyboardOptions = signedNumber)
    }
    Section(header = { HLSectionHeader(localizedString("customMetric.editor.display")) }) {
        LabeledContent(label = { HLRowTitle(localizedString("customMetric.editor.decimals")) }) {
            TextField(
                localizedString("customMetric.editor.decimals.placeholder"), fields.decimals, { fields = fields.copy(decimals = it) }, Modifier.testTag("customMetric.editor.decimals"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next), multilineTextAlignment = TextAlign.End,
            )
        }
        TextField(
            localizedString("customMetric.editor.description"), fields.description, { fields = fields.copy(description = it) }, Modifier.testTag("customMetric.editor.description"),
            growsVertically = true, minLines = 2, maxLines = 5,
        )
    }
    // A consent and no matter of display: the line under it says what it allows and that it can be taken back.
    Section(
        header = { HLSectionHeader(localizedString("customMetric.editor.analysis")) }, footer = { Text(localizedString("customMetric.editor.correlation.hint")) },
    ) {
        Toggle(fields.correlationEnabled, { fields = fields.copy(correlationEnabled = it) }, Modifier.testTag("customMetric.editor.correlation")) {
            HLRowTitle(localizedString("customMetric.editor.correlation"))
        }
    }
    inlineError?.let { Section { HLFormErrorText(it) } }
    HlFocusOnSettle(focus)
}

// inlined: isSaving: HLSheetActionRunner runs one save at a time
// inlined: focusedField, Field: HlFocusOnSettle, and the key "next" of the keyboard

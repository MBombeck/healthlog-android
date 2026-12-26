package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.localizedString

/** A number or words, the same control on both forms. */
@Composable
fun LabResultTypePicker(resultType: LabResultType, onSelect: (LabResultType) -> Unit) = HLAdaptiveSegmentedPicker(
    localizedString("labs.form.resultType"), LabResultType.entries, resultType, onSelect, { it.pickerLabel }, Modifier.testTag("labs.form.resultType.picker"),
)

/** One tap fills the field. Any other word can still be typed. */
@Composable
fun LabQualitativeSuggestionChips(text: String, onChange: (String) -> Unit) = HLFlowLayout {
    for (suggestion in LabQualitativeSuggestion.entries) {
        val label = suggestion.text
        HLChip(label, isSelected = text == label, Modifier.testTag("labs.form.qualSuggestion.${suggestion.rawValue}")) { onChange(label) }
    }
}

// omitted: id: an enum is its own key

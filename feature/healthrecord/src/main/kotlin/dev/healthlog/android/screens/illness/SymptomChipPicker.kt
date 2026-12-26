package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.util.folded
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

object SymptomChipPicker {
    /** Up to this many chips fit without searching. The web counts the same. */
    const val filterThreshold = 12

    fun showsFilter(count: Int): Boolean = count > filterThreshold

    /** The names that hold the text, and what is picked already. */
    fun filtered(definitions: List<SymptomDefinition>, filter: String, picked: List<String>): List<SymptomDefinition> {
        val needle = filter.trimmingWhitespacesAndNewlines().folded()
        if (needle.isEmpty()) return definitions
        return definitions.filter { it.id in picked || needle in it.label.orEmpty().folded() }
    }
}

/** The symptoms as chips, one tap each, with a filter from thirteen on. The last chip adds an own symptom; null where the person may only pick. */
@Composable
fun SymptomChipPicker(definitions: List<SymptomDefinition>, picked: List<String>, onToggle: (String) -> Unit, onAdd: (() -> Unit)? = null) {
    var filter by rememberSaveable { mutableStateOf("") }
    Column(Modifier.testTag("symptoms.edit.symptom"), Arrangement.spacedBy(HLSpace.sm)) {
        HLRowTitle(localizedString("symptoms.field.symptom"))
        if (SymptomChipPicker.showsFilter(count = definitions.size)) {
            TextField(
                localizedString("symptoms.filter.placeholder"), filter, { filter = it }, Modifier.testTag("symptoms.edit.filter"),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
        }
        val shown = SymptomChipPicker.filtered(definitions, filter = filter, picked = picked)
        if (shown.isEmpty()) HLEmptyNote(localizedString("symptoms.filter.empty"))
        if (shown.isNotEmpty() || onAdd != null) {
            HLFlowLayout {
                for (definition in shown) {
                    key(definition.id) {
                        HLChip(SymptomEventFormat.label(definition.label), definition.id in picked, Modifier.testTag("symptoms.chip.${definition.id}")) {
                            onToggle(definition.id)
                        }
                    }
                }
                if (onAdd != null) HLChip(localizedString("symptoms.manage.own"), isSelected = false, Modifier.testTag("symptoms.chip.add"), systemImage = "plus", action = onAdd)
            }
        }
    }
}
// omitted: selection: gone in iOS 1.7.3, where several symptoms are picked at once

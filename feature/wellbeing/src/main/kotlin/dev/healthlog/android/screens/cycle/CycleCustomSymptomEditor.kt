package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.cycle.CycleCustomSymptomDTO
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

internal sealed interface CycleCustomEditorTarget {
    data object Create : CycleCustomEditorTarget
    data class Edit(val target: CycleCustomSymptomDTO) : CycleCustomEditorTarget

    val symptom: CycleCustomSymptomDTO? get() = (this as? Edit)?.target
}

/** The name of a symptom of one's own. */
@Composable
internal fun CycleCustomSymptomEditor(target: CycleCustomEditorTarget, store: CycleStore, onSaved: (String) -> Unit) {
    val symptom = target.symptom
    val before = symptom?.displayLabel.orEmpty()
    var label by rememberSaveable { mutableStateOf(before) }
    var error by remember { mutableStateOf<String?>(null) }
    /** True when the sheet may close. */
    suspend fun save(): Boolean {
        error = null
        val key = if (symptom != null) symptom.key.takeIf { store.updateCustomSymptom(key = it, label = label) } else store.createCustomSymptom(label = label)?.key
        if (key != null) onSaved(key) else error = store.customSymptomsError ?: localized("cycle.custom.error.generic")
        return key != null
    }
    HLSheetScaffold(
        localizedString(if (symptom == null) "cycle.custom.create.title" else "cycle.custom.edit.title"),
        action = HLSheetAction.save(isEnabled = label.trimmingWhitespacesAndNewlines().isNotEmpty()) { save() },
        isDirty = label != before,
    ) {
        HLForm {
            Section {
                TextField(
                    localizedString("cycle.custom.label.placeholder"), label, { label = it.prefixCharacters(labelLimit) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            error?.let { Section { HLFormErrorText(it) } }
        }
    }
}

/** The field takes no more by itself. */
private const val labelLimit = 40

// inlined: id: a sheet here knows its item by itself

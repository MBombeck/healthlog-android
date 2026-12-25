package dev.healthlog.android.screens.illness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomIcon
import dev.healthlog.android.screens.mood.MoodTagIconName
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

object SymptomDefinitionSheet {
    /** The most the server takes. */
    const val labelMax = 40
}

/**
 * Names a symptom and picks its icon.
 *
 * @param definition the symptom that is changed, null for a new one
 * @param save writes name and icon; the sentence of a refusal, null once saved
 */
@Composable
fun SymptomDefinitionSheet(definition: SymptomDefinition?, save: suspend (label: String, icon: String) -> String?) {
    val seededLabel = remember { definition?.label.orEmpty() }
    val seededIcon = remember { definition?.icon ?: SymptomIcon.fallback }
    var label by remember { mutableStateOf(seededLabel) }
    var icon by remember { mutableStateOf(seededIcon) }
    var errorText by remember { mutableStateOf<String?>(null) }

    suspend fun confirm(): Boolean {
        errorText = null
        errorText = save(label.trimmingWhitespacesAndNewlines(), icon)
        return errorText == null
    }

    val isEnabled = label.trimmingWhitespacesAndNewlines().isNotEmpty()
    HLSheetScaffold(
        localizedString(if (definition == null) "symptoms.manage.new" else "symptoms.manage.edit"),
        action = if (definition == null) HLSheetAction.add(isEnabled = isEnabled) { confirm() } else HLSheetAction.save(isEnabled = isEnabled) { confirm() },
        isDirty = label != seededLabel || icon != seededIcon,
    ) {
        HLForm {
            Section {
                TextField(
                    localizedString("symptoms.manage.namePlaceholder"), label, { label = it.prefixCharacters(SymptomDefinitionSheet.labelMax) },
                    Modifier.testTag("symptoms.manage.name"),
                )
                HLFormPicker(
                    localizedString("mood.tags.edit.icon.title"), icon, { icon = it },
                    // An icon this version does not offer stays to choose while it is stored.
                    options = (SymptomIcon.allowList + seededIcon).distinct(), systemImage = { SymptomIcon.systemImage(it) },
                ) { SymptomIconName.label(it) }
            }
            errorText?.let { Section { HLFormErrorText(it) } }
        }
    }
}

/** What the picker calls an icon: the word of the mood tags where both lists hold it, else its own. */
object SymptomIconName {
    fun label(`for`: String): String = when (`for`) {
        "Snowflake" -> localized("symptoms.icon.name.Snowflake")
        "Droplet" -> localized("symptoms.icon.name.Droplet")
        "CircleDot" -> localized("symptoms.icon.name.CircleDot")
        "BatteryLow" -> localized("symptoms.icon.name.BatteryLow")
        "PersonStanding" -> localized("symptoms.icon.name.PersonStanding")
        "Drama" -> localized("symptoms.icon.name.Drama")
        "Cookie" -> localized("symptoms.icon.name.Cookie")
        "Soup" -> localized("symptoms.icon.name.Soup")
        else -> MoodTagIconName.label(`for`)
    }
}

// omitted: labelFocused, focusDelay: the keyboard comes with the tap into the one field
// inlined: Target, create, id, target: the parameter `definition`, null for a new one
// inlined: own: SymptomIconName.label
// inlined: HLRowTitle: HLFormPicker writes the title of its row

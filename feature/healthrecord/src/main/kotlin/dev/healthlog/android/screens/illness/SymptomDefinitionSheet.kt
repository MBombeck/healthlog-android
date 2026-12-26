package dev.healthlog.android.screens.illness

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
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HlFocusOnSettle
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
    sealed interface Target {
        data object Create : Target
        data class Edit(val symptom: SymptomDefinition) : Target

        val definition: SymptomDefinition? get() = (this as? Edit)?.symptom
    }

    /** The most characters the server takes for a name. */
    const val labelMax = 40
}

/** The `@State` of [SymptomDefinitionSheet]. */
class SymptomDefinitionSheetState(val target: SymptomDefinitionSheet.Target, private val save: suspend (label: String, icon: String) -> String?) {
    private val seededLabel = target.definition?.label.orEmpty()
    private val seededIcon = target.definition?.icon ?: SymptomIcon.fallback
    var label by mutableStateOf(seededLabel)
        private set
    var icon by mutableStateOf(seededIcon)
    var errorText: String? by mutableStateOf(null)
        private set

    /** The icon this build cannot offer stays selectable while it is stored. */
    val icons: List<String> = if (seededIcon in SymptomIcon.allowList) SymptomIcon.allowList else SymptomIcon.allowList + seededIcon
    val isDirty: Boolean get() = label != seededLabel || icon != seededIcon
    private val trimmedLabel: String get() = label.trimmingWhitespacesAndNewlines()

    fun onLabel(value: String) {
        label = value.prefixCharacters(SymptomDefinitionSheet.labelMax)
    }

    val confirmAction: HLSheetAction
        get() {
            val isEnabled = trimmedLabel.isNotEmpty()
            return if (target.definition == null) HLSheetAction.add(isEnabled) { confirm() } else HLSheetAction.save(isEnabled) { confirm() }
        }

    private suspend fun confirm(): Boolean {
        errorText = null
        errorText = save(trimmedLabel, icon)
        return errorText == null
    }
}

/** Names a symptom and picks its icon. [save] writes both; the sentence of a refusal, null once saved. */
@Composable
fun SymptomDefinitionSheet(target: SymptomDefinitionSheet.Target, save: suspend (label: String, icon: String) -> String?) {
    val state = remember { SymptomDefinitionSheetState(target, save) }
    val focus = remember { FocusRequester() }
    HlFocusOnSettle(focus)
    HLSheetScaffold(
        localizedString(if (target.definition == null) "symptoms.manage.new" else "symptoms.manage.edit"),
        size = HLSheetSize.Standard,
        action = state.confirmAction,
        isDirty = state.isDirty,
    ) {
        HLForm {
            Section {
                TextField(
                    localizedString("symptoms.manage.namePlaceholder"), state.label, state::onLabel, Modifier.focusRequester(focus).testTag("symptoms.manage.name"),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                HLFormPicker(localizedString("mood.tags.edit.icon.title"), state.icon, { state.icon = it }, state.icons, systemImage = SymptomIcon::systemImage) {
                    SymptomIconName.label(it)
                }
            }
            state.errorText?.let { Section { HLFormErrorText(it) } }
        }
    }
}

/** What TalkBack and the picker call an icon: the word of the mood tags where both lists hold it, else its own. */
object SymptomIconName {
    fun label(`for`: String): String = if (`for` in own) localized("symptoms.icon.name.$`for`") else MoodTagIconName.label(`for`)

    val own = setOf("Snowflake", "Droplet", "CircleDot", "BatteryLow", "PersonStanding", "Drama", "Cookie", "Soup")
}

// inlined: id: the sheet is told apart by its target itself
// inlined: HLRowTitle: HLFormPicker
// inlined: symptoms_icon_name_snowflake, symptoms_icon_name_droplet, symptoms_icon_name_circledot, symptoms_icon_name_batterylow, symptoms_icon_name_personstanding, symptoms_icon_name_drama, symptoms_icon_name_cookie, symptoms_icon_name_soup: SymptomIconName.own

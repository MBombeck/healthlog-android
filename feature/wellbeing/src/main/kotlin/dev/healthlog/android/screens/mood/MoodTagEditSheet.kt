package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.stores.MoodTagManagementStore
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

object MoodTagEditSheet {
    sealed interface Mode {
        data object Create : Mode
        data class Edit(val tag: MoodTagDTO) : Mode
    }

    /** What the server takes. */
    const val maximumLength = 40
}

/** The `@State` of the sheet, filled from the tag. */
private class MoodTagEditSheetState(val mode: MoodTagEditSheet.Mode, val store: MoodTagManagementStore) {
    private val tag = (mode as? MoodTagEditSheet.Mode.Edit)?.tag
    private val seededIcon = tag?.icon?.takeIf { it in MoodTagCatalog.customIconAllowList } ?: MoodTagCatalog.customIconAllowList.firstOrNull() ?: "Tag"
    private val seededGroup = store.groups.run {
        (if (tag == null) firstOrNull { it.key == MoodTagCatalog.customCategoryKey } else firstOrNull { group -> group.tags.any { it.key == tag.key } })?.key
            ?: firstOrNull()?.key.orEmpty()
    }
    private val seededLabel = tag?.localizedLabel.orEmpty()

    var label by mutableStateOf(seededLabel)
    var selectedIcon by mutableStateOf(seededIcon)
    var selectedGroupKey by mutableStateOf(seededGroup)

    private val trimmedLabel: String get() = label.trimmingWhitespacesAndNewlines()
    val isTooLong: Boolean get() = trimmedLabel.characterCount > MoodTagEditSheet.maximumLength
    val isEditing: Boolean get() = tag != null
    val isDirty: Boolean get() = label != seededLabel || selectedIcon != seededIcon || selectedGroupKey != seededGroup

    val action: HLSheetAction
        get() {
            val isEnabled = trimmedLabel.isNotEmpty() && !isTooLong && selectedGroupKey.isNotEmpty()
            return if (isEditing) HLSheetAction.save(isEnabled) { save() } else HLSheetAction.add(isEnabled) { save() }
        }

    /** True closes the sheet; what the server says against it stays on the page. */
    private suspend fun save(): Boolean {
        if (selectedGroupKey.isEmpty()) return false
        return if (tag == null) {
            store.createCustom(label = trimmedLabel, icon = selectedIcon, categoryKey = selectedGroupKey)
        } else {
            store.updateCustom(key = tag.key, label = trimmedLabel, icon = selectedIcon, categoryKey = selectedGroupKey)
        }
    }
}

/** A tag of the person's own: its name, its group, its icon. */
@Composable
fun MoodTagEditSheet(mode: MoodTagEditSheet.Mode, store: MoodTagManagementStore) {
    val state = remember { MoodTagEditSheetState(mode, store) }
    HLSheetScaffold(
        localizedString(if (state.isEditing) "mood.tags.edit.titleEdit" else "mood.tags.edit.titleCreate"),
        size = HLSheetSize.Standard,
        action = state.action,
        isDirty = state.isDirty,
    ) {
        HLPage {
            state.LabelCard()
            state.IconCard()
            store.mutationError?.let {
                Text(it.userFacingDescription, Modifier.fillMaxWidth().testTag("mood.tags.edit.error"), Font.hlSubhead, HLColor.statusBad)
            }
        }
    }
}

@Composable
private fun MoodTagEditSheetState.LabelCard() {
    val focus = remember { FocusRequester() }
    HlFocusOnSettle(focus)
    // The rule about the length is said when it is broken.
    HLCard(localizedString("mood.tags.edit.label.title"), footer = if (isTooLong) localizedString("mood.tags.edit.label.footer") else null) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            TextField(
                localizedString("mood.tags.edit.label.placeholder"), label,
                { label = it; store.clearMutationError() },
                Modifier.hlFieldPlate().focusRequester(focus).testTag("mood.tags.edit.label.field"),
                Font.hlBody,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            )
            HLFormPicker(
                localizedString("mood.tags.edit.group"), selectedGroupKey, { selectedGroupKey = it }, store.groups.map { it.key }, Modifier.testTag("mood.tags.edit.group"),
            ) { key -> store.groups.firstOrNull { it.key == key }?.localizedLabel.orEmpty() }
        }
    }
}

@Composable
private fun MoodTagEditSheetState.IconCard() = HLCard(localizedString("mood.tags.edit.icon.title")) {
    HLAdaptiveGrid(minimumTileWidth = 52.dp, maximumColumns = Int.MAX_VALUE, spacing = HLSpace.sm) {
        for (icon in MoodTagCatalog.customIconAllowList) {
            key(icon) {
                val isSelected = selectedIcon == icon
                Button(
                    { selectedIcon = icon },
                    Modifier.testTag("mood.tags.edit.icon.$icon").semantics {
                        contentDescription = MoodTagIconName.label(icon)
                        selected = isSelected
                    },
                    style = HLPressableButtonStyle.hlRow,
                ) {
                    Box(Modifier.fillMaxWidth().height(48.dp).selectableTile(isSelected), Alignment.Center) {
                        Image(MoodTagSFSymbol.symbolForAllowListIcon(icon), font = Font.system(20.dp), foregroundStyle = if (isSelected) HLAccent.userBrandTint else HLText.primary)
                    }
                }
            }
        }
    }
}

// inlined: HLRowTitle: HLFormPicker
// inlined: seed, seeded, isLabelValid, confirmAction, iconTile, labelFocused: the state is made from the tag
// inlined: HLSpace.sm 1 of 2: HLAdaptiveGrid sets both gaps with one number
// inlined: HLSpace.md 1 of 2, HLRadius.sm 0 of 1: hlFieldPlate
// inlined: HLRadius.md 0 of 1: selectableTile in MoodTagPicker.kt

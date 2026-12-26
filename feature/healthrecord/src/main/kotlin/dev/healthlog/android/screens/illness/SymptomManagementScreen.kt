package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLIconMenuButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomIcon
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SymptomDefinitionsStore
import dev.healthlog.android.util.Task

/**
 * The person's symptoms: add, rename, order, hide and delete. A symptom the
 * health data of the phone brought in can be renamed and hidden, not deleted:
 * it would come back with the next sample.
 */
@Composable
fun SymptomManagementScreen(container: AppContainer, onBack: () -> Unit) {
    val store = rememberPageStore("symptoms.manage") {
        SymptomDefinitionsStore(repository = SymptomEventsRepository(api = container.api), offReason = { container.moduleGate.offReason(ModuleKey.illness) })
    }
    var sheet by remember { mutableStateOf<SymptomDefinitionSheet.Target?>(null) }
    LaunchedEffect(Unit) { store.load() }
    HLNavigationPage(onBack, Modifier.testTag("symptoms.manage"), title = localizedString("symptoms.manage.title")) { HLPage { Content(store) { sheet = it } } }
    Sheet(sheet, { sheet = null }) { target ->
        SymptomDefinitionSheet(target) { label, icon -> target.definition?.let { store.update(it, label = label, icon = icon) } ?: if (target.definition == null) store.create(label = label, icon = icon) else null }
    }
}

@Composable
private fun Content(store: SymptomDefinitionsStore, open: (SymptomDefinitionSheet.Target) -> Unit) = when (val state = store.state) {
    SymptomDefinitionsStore.State.Loading -> HLCard(localizedString("symptoms.manage.title")) { HLBlockLoading(rows = 3) }
    is SymptomDefinitionsStore.State.Disabled -> FeatureDisabledCard(variant = FeatureDisabledCard.Variant.inline, reason = state.reason)
    SymptomDefinitionsStore.State.Failed -> HLCard(localizedString("symptoms.manage.title")) {
        HLBlockFailure(message = localizedString("symptoms.loadFailed")) { store.load() }
    }
    SymptomDefinitionsStore.State.Loaded -> Loaded(store, open)
}

@Composable
private fun Loaded(store: SymptomDefinitionsStore, open: (SymptomDefinitionSheet.Target) -> Unit) {
    store.mutationError?.let { HLCard { HLFormErrorText(it) } }
    Disabled(store.isMutating) {
        HLCard(localizedString("symptoms.manage.shown")) {
            Column(Modifier.fillMaxWidth()) {
                store.shown.forEachIndexed { index, definition -> key(definition.id) { SymptomRow(definition, store, open, index) } }
                HLSettingsActionRow(localizedString("symptoms.manage.new"), HLSettingsActionRow.Presents.create, Modifier.testTag("symptoms.manage.add")) {
                    open(SymptomDefinitionSheet.Target.Create)
                }
            }
        }
        if (store.hidden.isNotEmpty()) {
            HLCard(localizedString("Hidden")) {
                Column(Modifier.fillMaxWidth()) { for (definition in store.hidden) key(definition.id) { SymptomRow(definition, store, open, index = null) } }
            }
        }
    }
}

/** [index] is the place among the shown ones, null for a hidden one. */
@Composable
private fun SymptomRow(definition: SymptomDefinition, store: SymptomDefinitionsStore, open: (SymptomDefinitionSheet.Target) -> Unit, index: Int?) = HlDeleteConfirmation {
    val name = SymptomEventFormat.label(definition.label)
    val moveUp = localizedString("Move up")
    val moveDown = localizedString("Move down")
    val edit = localizedString("Edit")
    val hide = localizedString("Hide")
    val show = localizedString("Show")
    // Everything logged under the symptom goes with it: asked first.
    val delete = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(title = localizedString("symptoms.manage.delete.title"), message = localizedString("symptoms.manage.delete.body")) { store.delete(definition) },
    )
    Row(
        Modifier.fillMaxWidth().padding(vertical = HLSpace.sm).testTag("symptoms.manage.row.${definition.id}"),
        Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically,
    ) {
        HLRowGlyph(SymptomIcon.systemImage(definition.icon))
        HLRowTitle(name, Modifier.weight(1f))
        HLIconMenuButton("ellipsis", name, menu = {
            if (index != null) {
                Button(moveUp, "arrow.up", enabled = index > 0) { Task { store.move(definition, by = -1) } }
                Button(moveDown, "arrow.down", enabled = index < store.shown.lastIndex) { Task { store.move(definition, by = 1) } }
                Divider()
            } else {
                Button(show, "eye") { Task { store.setShown(definition, isActive = true) } }
            }
            Button(edit, "pencil") { open(SymptomDefinitionSheet.Target.Edit(definition)) }
            if (index != null) Button(hide, "eye.slash") { Task { store.setShown(definition, isActive = false) } }
            if (!definition.isBuiltIn) HLDeleteMenuItem(delete)
        })
    }
}
// omitted: DemoNotice, intercept: the public demo refuses a write itself, and the page says so
// inlined: HLIconButton: HLIconMenuButton
// inlined: row, moveButtons, editButton, deleteItem, change: the row of a shown and of a hidden symptom

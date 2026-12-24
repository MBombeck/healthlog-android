package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLIconMenuButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCategoryDTO
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.stores.MoodTagManagementStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The order of groups and tags, what is shown, and the tags of the person's own. A page of the sheet the mood is logged in. */
@Composable
fun MoodTagManagementScreen(store: MoodTagManagementStore) {
    var showCreateTag by remember { mutableStateOf(false) }
    var editingTag by remember { mutableStateOf<MoodTagDTO?>(null) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<MoodTagCategoryDTO?>(null) }
    LaunchedEffect(Unit) { store.load() }
    HLPage {
        val loadError = store.loadError
        if (loadError != null && !store.didLoad) {
            HLCard(localizedString("mood.tags.manage.title")) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                    Text(loadError.userFacingDescription, HLTextRole.factLabel)
                    HLButton(HLControlWord.retry.text, variant = HLButton.Variant.secondary) { Task { store.load() } }
                }
            }
        } else {
            store.mutationError?.let {
                HLCard(localizedString("Error")) { Text(it.userFacingDescription, font = Font.hlSubhead, foregroundStyle = HLColor.statusBad) }
            }
            GroupsCard(store, onAdd = { store.clearMutationError(); showCreateGroup = true }, onEdit = { store.clearMutationError(); editingGroup = it })
            TagsCard(store, onAdd = { store.clearMutationError(); showCreateTag = true }, onEdit = { store.clearMutationError(); editingTag = it })
            ArchivedCard(store)
        }
    }
    Sheet(showCreateTag, onDismiss = { showCreateTag = false }) { MoodTagEditSheet(MoodTagEditSheet.Mode.Create, store) }
    Sheet(editingTag, onDismiss = { editingTag = null }) { MoodTagEditSheet(MoodTagEditSheet.Mode.Edit(it), store) }
    Sheet(showCreateGroup, onDismiss = { showCreateGroup = false }) { MoodTagGroupEditSheet(null, store) }
    Sheet(editingGroup, onDismiss = { editingGroup = null }) { MoodTagGroupEditSheet(it, store) }
}

// MARK: - Groups

@Composable
private fun GroupsCard(store: MoodTagManagementStore, onAdd: () -> Unit, onEdit: (MoodTagCategoryDTO) -> Unit) = HLCard(localizedString("mood.tags.manage.groups.title")) {
    Column(Modifier.fillMaxWidth()) {
        store.groups.forEachIndexed { index, group -> key(group.key) { HlDeleteConfirmation { GroupRow(group, index, store) { onEdit(group) } } } }
        HLSettingsActionRow(localizedString("mood.tags.manage.group.add"), HLSettingsActionRow.Presents.create, action = onAdd)
    }
}

@Composable
private fun GroupRow(group: MoodTagCategoryDTO, index: Int, store: MoodTagManagementStore, onEdit: () -> Unit) = ManagedRow(group.sfSymbol) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
        Text(group.localizedLabel, HLTextRole.prose)
        Text(localizedString("mood.tags.manage.group.tagCount", group.tags.count { !it.archived }), HLTextRole.footnote)
    }
    val moveUp = localizedString("Move up")
    val moveDown = localizedString("Move down")
    val edit = localizedString("Edit")
    // A group takes its tags along, so it is asked first.
    val delete = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(
            title = localizedString("mood.tags.manage.group.delete.title"),
            message = localizedString("mood.tags.manage.group.delete.body", group.tags.count { it.custom }),
        ) { store.deleteGroup(key = group.key) },
    )
    HLIconMenuButton("ellipsis", group.localizedLabel, menu = {
        Button(moveUp, "arrow.up", enabled = index > 0) { Task { store.moveGroup(key = group.key, by = -1) } }
        Button(moveDown, "arrow.down", enabled = index < store.groups.lastIndex) { Task { store.moveGroup(key = group.key, by = 1) } }
        if (group.custom) {
            Divider()
            Button(edit, "pencil", action = onEdit)
            HLDeleteMenuItem(delete)
        }
    })
}

/** A symbol in its column, what [content] says, and the menu at the end. */
@Composable
private fun ManagedRow(symbol: String, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = HLSpace.sm), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
        Box(Modifier.width(24.dp).clearAndSetSemantics {}, Alignment.Center) { Image(symbol, foregroundStyle = HLText.secondary) }
        content()
    }

// MARK: - Tags

@Composable
private fun TagsCard(store: MoodTagManagementStore, onAdd: () -> Unit, onEdit: (MoodTagDTO) -> Unit) = HLCard(localizedString("mood.tags.manage.tags.title")) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
        for (group in store.groups) {
            val tags = group.tags.filter { !it.archived }
            // A heading over nothing would look like an error.
            if (tags.isEmpty()) continue
            key(group.key) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
                    HLCardLabel(group.localizedLabel)
                    tags.forEachIndexed { index, tag -> key(tag.key) { TagRow(tag, group, index, tags.size, store) { onEdit(tag) } } }
                }
            }
        }
        HLSettingsActionRow(localizedString("mood.tags.manage.custom.add"), HLSettingsActionRow.Presents.create, action = onAdd)
    }
}

@Composable
private fun TagRow(tag: MoodTagDTO, group: MoodTagCategoryDTO, index: Int, count: Int, store: MoodTagManagementStore, onEdit: () -> Unit) =
    ManagedRow(MoodTagSFSymbol.symbolForTag(tag)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
            Text(tag.localizedLabel, font = Font.hlSubhead, foregroundStyle = if (tag.hidden) HLText.tertiary else HLText.primary)
            if (tag.isRated) Text(HLNumberFormat.range("${tag.scaleMin}", "${tag.scaleMax}"), HLTextRole.footnote)
        }
        UsageBadge(tag)
        val words = TagMenuWords()
        HLIconMenuButton("ellipsis", tag.localizedLabel, menu = {
            Button(words.moveUp, "arrow.up", enabled = index > 0) { Task { store.moveTagWithinGroup(key = tag.key, groupKey = group.key, by = -1) } }
            Button(words.moveDown, "arrow.down", enabled = index < count - 1) { Task { store.moveTagWithinGroup(key = tag.key, groupKey = group.key, by = 1) } }
            // iOS opens these in a menu of their own; here they stand under their heading.
            Section(words.moveToGroup) {
                for (target in store.groups) {
                    if (target.key != group.key) Button(target.localizedLabel, "folder") { Task { store.moveTag(key = tag.key, to = target.key) } }
                }
            }
            Divider()
            if (tag.custom) {
                Button(words.edit, "pencil", action = onEdit)
                Button(words.archive, "archivebox") { Task { store.setCustomActive(key = tag.key, isActive = false) } }
            } else {
                Button(if (tag.hidden) words.show else words.hide, if (tag.hidden) "eye" else "eye.slash") { Task { store.setCatalogueHidden(key = tag.key, hidden = !tag.hidden) } }
            }
        })
    }

/** The words of the menu: it is built outside of the composition. */
private class TagMenuWords(
    val moveUp: String,
    val moveDown: String,
    val moveToGroup: String,
    val edit: String,
    val archive: String,
    val show: String,
    val hide: String,
)

@Composable
private fun TagMenuWords() = TagMenuWords(
    localizedString("Move up"), localizedString("Move down"), localizedString("Move to group"), localizedString("Edit"),
    localizedString("Archive"), localizedString("Show"), localizedString("Hide"),
)

/** On how many entries the tag is. */
@Composable
private fun UsageBadge(tag: MoodTagDTO) {
    val count = tag.usageCount ?: return
    val spoken = localizedString("mood.tags.manage.usage", count)
    HLBadge(HLValueFormat.number(count.toDouble(), fractionDigits = 0..0), Modifier.clearAndSetSemantics { contentDescription = spoken })
}

// MARK: - Archive

@Composable
private fun ArchivedCard(store: MoodTagManagementStore) {
    if (store.archivedCustomTags.isEmpty()) return
    val restore = localizedString("Restore")
    HLCard(localizedString("mood.tags.manage.archived.title")) {
        Column(Modifier.fillMaxWidth()) {
            for (tag in store.archivedCustomTags) {
                key(tag.key) {
                    HlDeleteConfirmation {
                        ManagedRow(MoodTagSFSymbol.symbolForTag(tag)) {
                            Text(tag.localizedLabel, Modifier.weight(1f), Font.hlSubhead)
                            UsageBadge(tag)
                            val purge = rememberDeleteMenuEntry(purgeAction(tag, store))
                            HLIconMenuButton("ellipsis", tag.localizedLabel, menu = {
                                Button(restore, "arrow.uturn.backward") { Task { store.setCustomActive(key = tag.key, isActive = true) } }
                                HLDeleteMenuItem(purge)
                            })
                        }
                    }
                }
            }
        }
    }
}

/** For good: the tag goes from every entry, so it is asked first and the entries are counted. */
@Composable
private fun purgeAction(tag: MoodTagDTO, store: MoodTagManagementStore) = HLDeleteAction.confirmed(
    title = localizedString("mood.tags.manage.purge.title"),
    message = tag.usageCount?.let { localizedString("mood.tags.manage.purge.body", it) } ?: localizedString("mood.tags.manage.purge.bodyNoCount"),
    word = localizedString("mood.tags.manage.purge.confirm"),
) { store.deleteCustom(key = tag.key, purge = true) }

// MARK: - A group of one's own

private class MoodTagGroupEditSheetState(val group: MoodTagCategoryDTO?, val store: MoodTagManagementStore) {
    private val seededLabel = group?.localizedLabel.orEmpty()
    private val seededIcon = group?.icon ?: "Tag"
    var label by mutableStateOf(seededLabel)
    var icon by mutableStateOf(seededIcon)
    val trimmedLabel: String get() = label.trimmingWhitespacesAndNewlines()
    val isDirty: Boolean get() = label != seededLabel || icon != seededIcon

    /** True closes the sheet. */
    suspend fun save(): Boolean =
        if (group == null) store.createGroup(label = trimmedLabel, icon = icon) else store.updateGroup(key = group.key, label = trimmedLabel, icon = icon)
}

/** Null makes a new one. */
@Composable
private fun MoodTagGroupEditSheet(group: MoodTagCategoryDTO?, store: MoodTagManagementStore) {
    val state = remember { MoodTagGroupEditSheetState(group, store) }
    val focus = remember { FocusRequester() }
    HlFocusOnSettle(focus)
    HLSheetScaffold(
        localizedString(if (group == null) "mood.tags.manage.group.create" else "mood.tags.manage.group.edit"),
        size = HLSheetSize.Standard,
        action = HLSheetAction.save(isEnabled = state.trimmedLabel.characterCount in 1..MoodTagEditSheet.maximumLength) { state.save() },
        isDirty = state.isDirty,
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("mood.tags.manage.group.details")) }) {
                TextField(
                    localizedString("mood.tags.edit.label.placeholder"), state.label, { state.label = it }, Modifier.focusRequester(focus),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                HLFormPicker(
                    localizedString("mood.tags.edit.icon.title"), state.icon, { state.icon = it }, MoodTagCatalog.customIconAllowList,
                    systemImage = MoodTagSFSymbol::symbolForAllowListIcon,
                ) { MoodTagIconName.label(it) }
            }
            store.mutationError?.let { Section { HLFormErrorText(it.userFacingDescription) } }
        }
    }
}

// omitted: menu: the groups a tag can move to stand in the same menu under their heading
// inlined: HLIconButton, HLRowTitle: HLIconMenuButton and HLFormPicker
// inlined: loadErrorCard, mutationErrorCard: in the page
// inlined: HLSpace.md 2 of 4, HLSpace.sm 1 of 3: ManagedRow is the row of a group, of a tag and of an archived one

package dev.healthlog.android.screens.visits

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.PractitionerEntry
import dev.healthlog.android.models.SeriesPractitioner
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task

data object PractitionersRoute

/** The choice of a form: the entry it holds, the one its record names already, and a word when an entry was deleted here. */
class PractitionerChoice(val selected: () -> String?, val original: String?, val onDeleted: (String) -> Unit = {}, val choose: (String?) -> Unit)

/** The address book on its own page, from the visits. */
@Composable
fun PractitionersScreen(container: AppContainer, onBack: () -> Unit) {
    var editing: PractitionerEditTarget? by remember { mutableStateOf(null) }
    val canAdd = container.visitPermissions.canAdd && container.practitionersStore.entries.isNotEmpty()
    val add = HLTabHeaderAction.add(localizedString("practitioners.createTitle"), "practitioners.add") { editing = PractitionerEditTarget.New }
    HlDeleteConfirmation {
        HLNavigationPage(onBack, title = localizedString("practitioners.title"), actions = if (canAdd) HLTabHeaderActions(add) else HLTabHeaderActions.none) {
            PractitionersList(container, choice = null, editing, { editing = it })
        }
    }
}

/** The same list in a form, on a page of its sheet: a tap chooses and goes back. Adding stands under the list, because that page has no bar of its own. */
@Composable
fun PractitionerChoiceScreen(container: AppContainer, choice: PractitionerChoice) {
    var editing: PractitionerEditTarget? by remember { mutableStateOf(null) }
    HlDeleteConfirmation { PractitionersList(container, choice, editing, { editing = it }) }
}

@Composable
private fun PractitionersList(container: AppContainer, choice: PractitionerChoice?, editing: PractitionerEditTarget?, edit: (PractitionerEditTarget?) -> Unit) {
    val store = container.practitionersStore
    val permissions = container.visitPermissions
    var query by rememberSaveable { mutableStateOf("") }
    var error: String? by remember { mutableStateOf(null) }
    LaunchedEffect(store) { store.load() }
    val delete: suspend (PractitionerEntry) -> Unit = { entry ->
        error = store.delete(entry)
        if (error == null && choice != null) {
            choice.choose(PractitionerEntry.choice(choice.selected(), afterDeleting = entry.id, original = choice.original))
            choice.onDeleted(entry.id)
        }
    }
    val stack = LocalHlSheetStack.current
    val choose: (String?) -> Unit = {
        choice?.choose?.invoke(it)
        stack?.pop()
    }
    HLForm(Modifier.testTag("practitioners.list")) {
        if (store.entries.size > VisitListSearch.threshold) HLSearchField(localizedString("documents.filter.searchPrompt"), query, { query = it })
        when {
            store.hasFailed -> HLAsyncListErrorRow { store.load() }
            !store.hasLoaded -> HLAsyncListSkeletonRows()
            store.entries.isEmpty() -> EmptyBook(permissions.canAdd) { edit(PractitionerEditTarget.New) }
            else -> {
                val shown = PractitionerWording.matching(query, store.entries)
                Section {
                    if (choice != null) HLChoiceRow(localizedString("vaccinations.form.siteNone"), modifier = Modifier.testTag("practitioners.none"), isSelected = choice.selected() == null) { choose(null) }
                    for (entry in shown) {
                        key(entry.id) { EntryRow(entry, permissions.canManage, isChosen = choice?.let { it.selected() == entry.id }, { choose(entry.id) }, { edit(PractitionerEditTarget.Edit(entry)) }) { delete(entry) } }
                    }
                }
                if (shown.isEmpty()) HlStateFreeArea { HLEmptyState(PractitionerWording.symbol, localizedString("visits.link.noMatch")) }
                if (choice != null && permissions.canAdd) {
                    HLLinkButton(localizedString("practitioners.createTitle"), Modifier.testTag("practitioners.add"), systemImage = "plus", alignment = HLLinkButton.Alignment.leading) {
                        edit(PractitionerEditTarget.New)
                    }
                }
            }
        }
        error?.takeIf { it.isNotEmpty() }?.let { HLFormErrorText(it) }
    }
    Sheet(editing, { edit(null) }) { target ->
        PractitionerSheet(store, target.entry) { saved ->
            // A new entry was added to be chosen.
            if (target.entry == null) choice?.choose?.invoke(saved.id)
            // The visits show the name of the address book.
            val visits = container.visitsStore
            if (target.entry != null && visits.hasLoaded) Task { visits.load(forceRevalidate = true) }
        }
    }
}

@Composable
private fun EmptyBook(canAdd: Boolean, add: () -> Unit) = HlStateFreeArea {
    HLEmptyState(PractitionerWording.symbol, localizedString("practitioners.empty")) {
        if (canAdd) HLButton(localizedString("practitioners.createTitle"), Modifier.testTag("practitioners.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary, action = add)
    }
}

/** [isChosen] is null outside a choice. Editing and removing only for who may manage the record. */
@Composable
private fun EntryRow(entry: PractitionerEntry, canManage: Boolean, isChosen: Boolean?, choose: () -> Unit, edit: () -> Unit, delete: suspend () -> Unit) {
    val title = PractitionerWording.title(entry)
    val detail = PractitionerWording.detail(entry)
    val content = @Composable { row: Modifier ->
        when {
            isChosen != null -> HLChoiceRow(title, detail, row.testTag("practitioners.option"), isSelected = isChosen, action = choose)
            canManage -> HLRowButton(edit, row.testTag("practitioners.row")) { HLRow(title, detail = detail, accessory = HLRowAccessory.Chevron, leading = { HLRowGlyph(PractitionerWording.symbol) }) }
            else -> HLRow(title, row, detail = detail, leading = { HLRowGlyph(PractitionerWording.symbol) })
        }
    }
    if (!canManage) return content(Modifier)
    val question = HLDeleteAction.confirmed(localizedString("practitioners.deleteTitle"), localizedString("practitioners.deleteDescription")) { delete() }
    HlRowActions(question, HLRowEdit(localizedString("Edit"), edit)) { content(it) }
}

/** What the sheet of the address book opens on. */
sealed interface PractitionerEditTarget {
    val entry: PractitionerEntry? get() = null

    data object New : PractitionerEditTarget
    data class Edit(override val entry: PractitionerEntry) : PractitionerEditTarget
}

/** How an entry reads in a list and in a form. */
object PractitionerWording {
    const val symbol = "stethoscope"

    fun title(entry: PractitionerEntry): String = VisitsPresentation.trimmed(entry.name) ?: VisitsPresentation.trimmed(entry.practice).orEmpty()

    /** The practice only beside a name. */
    fun detail(entry: PractitionerEntry): String? =
        HLRowDetail.joined(listOf(VisitsPresentation.trimmed(entry.specialty), VisitsPresentation.trimmed(entry.practice).takeIf { it != title(entry) }))

    fun matching(query: String, entries: List<PractitionerEntry>): List<PractitionerEntry> = entries.filter { VisitListSearch.matches(query, listOf(it.name, it.practice, it.specialty)) }
}

/**
 * The doctor or the practice in a form, and the way to the address book. One row
 * for visits, vaccinations and treatment series. [current] is who the record
 * names already: shown before the address book is read, and when it left it.
 */
@Composable
fun PractitionerPickerRow(container: AppContainer, title: String, selected: () -> String?, current: SeriesPractitioner?, onDeleted: (String) -> Unit = {}, choose: (String?) -> Unit) {
    val store = container.practitionersStore
    val stack = LocalHlSheetStack.current
    LaunchedEffect(store) { if (!store.hasLoaded) store.load() }
    val id = selected()
    val name = store.entry(id)?.let(PractitionerWording::title) ?: current?.takeIf { it.id == id }?.displayName
    val page = localizedString("practitioners.title")
    HLSettingsActionRow(
        title, HLSettingsActionRow.Presents.push, Modifier.testTag("practitioners.field"), trailing = { HLSettingsRowValueText(name ?: localizedString("vaccinations.form.siteNone")) },
    ) { stack?.push(page) { PractitionerChoiceScreen(container, PractitionerChoice(selected, current?.id, onDeleted, choose)) } }
}

// inlined: PractitionerRowActions, emptySection, actions, namesChanged: PractitionersList and EntryRow
// inlined: selection: PractitionerChoice
// inlined: HLAsyncListErrorRow, hlFreeAreaListRow: above, HlStateFreeArea

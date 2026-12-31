package dev.healthlog.android.screens.vaccinations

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
import dev.healthlog.android.designsystem.HLAsyncListPhase
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.MenuContent
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.VaccinationsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The doses by vaccine or by year. [permissions] are those of the record that is open. */
@Composable
fun VaccinationsScreen(container: AppContainer, permissions: VaccinationPermissions, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) {
    val store = container.vaccinationsStore
    val path = LocalNavigationPath.current
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Vaccination?>(null) }
    LaunchedEffect(Unit) { store.load() }
    val phase = phase(store)
    val settings = if (phase == HLLoadPhase.Loaded && store.isByVaccine != null) {
        HLTabHeaderAction.settingsMenu(localizedString("workouts.settings.label"), "vaccinations.settings") { VaccinationsSettingsMenu(store) }
    } else {
        null
    }
    HLNavigationPage(
        onBack,
        Modifier.testTag("vaccinations.screen"),
        title = localizedString("vaccinations.title"),
        // An empty list has the button in its middle, so there is no second one.
        actions = if (permissions.canAdd && phase == HLLoadPhase.Loaded) {
            HLTabHeaderActions(listOfNotNull(settings, HLTabHeaderAction.add(localizedString("vaccinations.createTitle"), "vaccinations.toolbar.add") { showAdd = true }))
        } else {
            HLTabHeaderActions(listOfNotNull(settings))
        },
    ) {
        HLAsyncListScreen(
            phase = phase,
            refresh = { store.load(forceRevalidate = true) },
            loading = { HLAsyncListSkeletonRows() },
            empty = { EmptyRows(permissions) { showAdd = true } },
        ) {
            store.lastError?.let { Section { HLFormErrorText(it) } }
            val row = @Composable { dose: Vaccination, lines: Pair<String, String?>? ->
                DoseRow(
                    dose, lines, store, canManage = permissions.canManage,
                    open = { path?.add(PushedPage { VaccinationDetailScreen(container, dose.id, permissions, openRelated, onBack = { path.pop() }) }) },
                    edit = { editing = dose },
                )
            }
            if (store.isByVaccine == true) {
                for (group in VaccinationsPresentation.vaccineGroups(store.vaccinations)) {
                    key(group.id) {
                        Section(header = { HLSectionHeader(group.title, rank = HLSectionRank.group) }) {
                            for (at in group.rows) key(at.dose.id) { row(at.dose, VaccinationsPresentation.lines(at, group.title)) }
                        }
                    }
                }
            } else {
                for (group in VaccinationsPresentation.yearGroups(store.vaccinations)) {
                    key(group.id) {
                        Section(header = { HLSectionHeader(group.title, rank = HLSectionRank.group) }) {
                            for (dose in group.doses) key(dose.id) { row(dose, null) }
                        }
                    }
                }
            }
            Section(footer = { HLSyncStatusFooter(screenLoading = store.isLoading) }) {}
        }
    }
    Sheet(showAdd, { showAdd = false }) { VaccinationSheet(container, dose = null, permissions) }
    Sheet(editing, { editing = null }) { VaccinationSheet(container, it, permissions) }
}

/** By vaccine or by date. The choice counts on the web too. */
private fun MenuContent.VaccinationsSettingsMenu(store: VaccinationsStore) {
    for (byVaccine in listOf(true, false)) {
        Button(
            localized(if (byVaccine) "vaccinations.view.byVaccine" else "vaccinations.view.byDate"), isSelected = store.isByVaccine == byVaccine,
            identifier = if (byVaccine) "vaccinations.settings.byVaccine" else "vaccinations.settings.byDate",
        ) { Task { store.group(byVaccine) } }
    }
}

private fun phase(store: VaccinationsStore): HLAsyncListPhase = when {
    !store.isEmpty -> HLLoadPhase.Loaded
    store.isLoading || !store.hasLoaded && store.lastError == null -> HLLoadPhase.Loading
    store.lastError != null && !store.hasLoaded -> HLLoadPhase.Error { store.load() }
    else -> HLLoadPhase.Empty
}

@Composable
private fun EmptyRows(permissions: VaccinationPermissions, add: () -> Unit) = HLEmptyState(
    VaccinationsPresentation.symbol,
    localizedString("vaccinations.empty.title"),
    Modifier.testTag("vaccinations.empty"),
    message = localizedString("vaccinations.empty.description"),
    actions = if (permissions.canAdd) {
        { HLButton(localizedString("vaccinations.createTitle"), Modifier.testTag("vaccinations.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary, action = add) }
    } else {
        null
    },
)

/** Who only reads has no swipe. */
@Composable
private fun DoseRow(dose: Vaccination, lines: Pair<String, String?>?, store: VaccinationsStore, canManage: Boolean, open: () -> Unit, edit: () -> Unit) {
    val row = @Composable { modifier: Modifier -> HlRowLink(open, modifier.testTag("vaccinations.list.row")) { VaccinationRow(dose, lines = lines) } }
    if (!canManage) return row(Modifier)
    HlSwipeDelete(
        HLDeleteAction.undoable { store.delete(dose) },
        also = listOf(HLSwipeAction(localizedString("vaccinations.editTitle"), "pencil", action = edit)),
        content = row,
    )
}

/** The vaccine over the day and its place in the series. The link around it reads them as one. */
@Composable
fun VaccinationRow(dose: Vaccination, modifier: Modifier = Modifier, lines: Pair<String, String?>? = null) = HLRow(
    lines?.first ?: VaccinationsPresentation.title(dose),
    modifier,
    detail = if (lines == null) VaccinationsPresentation.detail(dose) else lines.second,
    leading = { HLRowGlyph(VaccinationsPresentation.symbol) },
)
// omitted: HLListDetail, HLPaneSelection, selection, showsDetailBeside, detailPane: the dose beside its list, on a window wide enough for two
// omitted: SectionRootHeader: the heading of a page that is a tab of a side bar
// inlined: hlSectionRootTitle, VaccinationRoute: the title of the page, and the page itself on the stack
// inlined: ErrorState: HLAsyncListScreen draws the failed state
// omitted: HLRowButton: chooses the dose beside its list, on a window wide enough for two
// omitted: hlDeleteConfirmation: no row here asks, a deletion can be taken back
// omitted: hlHoldsPane, hlPaneRow: the dose beside its list
// inlined: hlRowActions: HlRowActions

package dev.healthlog.android.screens.vaccinations

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.stores.PractitionersStore
import dev.healthlog.android.stores.VaccinationsStore

/** One dose with everything that is known about it. */
@Composable
fun VaccinationDetailScreen(store: VaccinationsStore, addressBook: PractitionersStore, doseID: String, permissions: VaccinationPermissions, onBack: () -> Unit) {
    val dose = store.vaccination(id = doseID)
    var showEdit by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(doseID) { if (!store.hasLoaded) store.load() }
    HlDeleteConfirmation {
        HLNavigationPage(
            onBack,
            Modifier.testTag("vaccinations.detail"),
            title = dose?.let(VaccinationsPresentation::title) ?: localizedString("vaccinations.title"),
            actions = actions(dose, permissions, store, edit = { showEdit = true }, deleted = LocalDismiss.current),
        ) {
            HLPage {
                if (dose != null) {
                    VaccinationDetailContent(dose)
                    store.lastError?.let { HLFormErrorText(it) }
                } else if (store.isLoading || !store.hasLoaded) {
                    HlStateFreeArea { HLInlineProgress() }
                } else {
                    HlStateFreeArea {
                        HLEmptyState(VaccinationsPresentation.symbol, localizedString("vaccinations.notFound"), Modifier.testTag("vaccinations.detail.notFound"))
                    }
                }
            }
        }
    }
    Sheet(showEdit, { showEdit = false }) { store.vaccination(id = doseID)?.let { VaccinationSheet(store, addressBook, it) } }
}

/** Edit and delete in one menu, and none for who may not. */
@Composable
private fun actions(dose: Vaccination?, permissions: VaccinationPermissions, store: VaccinationsStore, edit: () -> Unit, deleted: () -> Unit): HLTabHeaderActions {
    val editTitle = localizedString("vaccinations.editTitle")
    val entry = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(title = localizedString("vaccinations.deleteTitle"), message = localizedString("vaccinations.deleteDescription")) {
            if (dose != null && store.delete(dose)) deleted()
        },
    )
    if (dose == null || !permissions.canManage) return HLTabHeaderActions.none
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "vaccinations.detail.menu") {
            Button(editTitle, systemImage = "pencil", identifier = "vaccinations.detail.edit", action = edit)
            HLDeleteMenuItem(entry)
        },
    )
}

/** Only what is known has a line. */
@Composable
fun VaccinationDetailContent(dose: Vaccination) {
    HLCard(modifier = Modifier.testTag("vaccinations.detail.facts")) {
        HLFactGroup {
            HLFactRow(localizedString("vaccinations.form.date"), VaccinationsPresentation.day(dose))
            VaccinationsPresentation.ownWording(dose)?.let { HLFactRow(localizedString("vaccinations.form.freeTextLabel"), it) }
            VaccinationsPresentation.seriesText(dose)?.let { HLFactRow(localizedString("vaccinations.field.series"), it) }
            VaccinationsPresentation.trimmed(dose.lotNumber)?.let { HLFactRow(localizedString("vaccinations.form.lot"), it) }
            VaccinationsPresentation.lotExpiry(dose)?.let { HLFactRow(localizedString("vaccinations.form.lotExpiry"), it) }
            dose.practitioner?.let { VaccinationsPresentation.practitionerLines(name = it.name, practice = it.practice) }?.let { (title, detail) ->
                HLFactRow(localizedString("vaccinations.form.practitioner"), title, detail = detail)
            }
            dose.site?.let { HLFactRow(localizedString("vaccinations.form.site"), it.label) }
        }
    }
    val note = VaccinationsPresentation.note(dose.note) ?: return
    HLSectionHeader(localizedString("vaccinations.form.note"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("vaccinations.detail.note")) {
        SelectionContainer { Text(note, HLTextRole.prose, Modifier.fillMaxWidth()) }
    }
}
// omitted: isEmbedded, HLColumnHeader: the dose beside its list, on a window wide enough for two; here every page stands alone
// inlined: VisitNoteText: the text of the note, which can be marked and copied

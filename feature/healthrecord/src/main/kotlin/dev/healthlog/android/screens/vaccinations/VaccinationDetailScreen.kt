package dev.healthlog.android.screens.vaccinations

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationBoosterOffer
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.models.VaccinationRenewal
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.screens.imaging.ImagingFileRow
import dev.healthlog.android.screens.imaging.ImagingLinkedFile
import dev.healthlog.android.screens.shared.RecordUnreadState
import dev.healthlog.android.screens.visits.VisitNoteText
import dev.healthlog.android.screens.visits.VisitsPresentation
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.RecordRefreshResult
import dev.healthlog.android.stores.VaccinationsStore

/** One dose with everything that is known about it. The page reads it itself, so one that is not in the list yet opens as well. */
@Composable
fun VaccinationDetailScreen(container: AppContainer, doseID: String, permissions: VaccinationPermissions, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) {
    val store = container.vaccinationsStore
    val dose = store.vaccination(id = doseID)
    var editing by remember { mutableStateOf<Vaccination?>(null) }
    // What reading the dose on its own came to.
    var answer by remember { mutableStateOf<RecordRefreshResult?>(null) }
    // The dose first, then the list when nothing has read it yet: the booster comes from there, and offline the stored list may still have the dose.
    val read: suspend () -> Unit = {
        val result = store.refresh(doseID)
        if (!store.hasLoaded) store.load()
        answer = result
    }
    LaunchedEffect(doseID) { read() }
    HlDeleteConfirmation {
        HLNavigationPage(
            onBack,
            Modifier.testTag("vaccinations.detail"),
            title = dose?.let(VaccinationsPresentation::title) ?: localizedString("vaccinations.title"),
            actions = actions(dose, permissions, store, edit = { editing = dose }, deleted = LocalDismiss.current),
        ) {
            HLPage {
                if (dose != null) {
                    VaccinationDetailContent(
                        dose,
                        renewal = VaccinationBoosterOffer.renewal(dose, store.renewals, doses = store.vaccinations),
                        files = if (container.moduleGate.isEnabled(ModuleKey.inboundDocuments)) VaccinationsPresentation.files(store.documents[dose.id]) else emptyList(),
                        openRelated = openRelated,
                    )
                    store.lastError?.let { HLFormErrorText(it) }
                } else {
                    RecordUnreadState(answer, VaccinationsPresentation.symbol, localizedString("vaccinations.notFound"), "vaccinations.detail.notFound", retry = read)
                }
            }
        }
    }
    Sheet(editing, { editing = null }) { VaccinationSheet(container, it, permissions) }
}

/** Edit and delete in one menu, and none for who may not. */
@Composable
private fun actions(dose: Vaccination?, permissions: VaccinationPermissions, store: VaccinationsStore, edit: () -> Unit, deleted: () -> Unit): HLTabHeaderActions {
    val editTitle = localizedString("vaccinations.editTitle")
    val entry = rememberDeleteMenuEntry(
        HLDeleteAction.undoable { if (dose != null && store.delete(dose)) deleted() },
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
fun VaccinationDetailContent(
    dose: Vaccination,
    renewal: VaccinationRenewal? = null,
    files: List<ImagingLinkedFile> = emptyList(),
    openRelated: (RelatedLink) -> (() -> Unit)? = { null },
) {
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
            renewal?.let(VaccinationsPresentation::boosterDay)?.let { HLFactRow(localizedString("vaccinations.booster.next"), it) }
        }
    }
    VisitsPresentation.note(dose.note)?.let { note ->
        HLSectionHeader(localizedString("vaccinations.form.note"), rank = HLSectionRank.area)
        HLCard(modifier = Modifier.testTag("vaccinations.detail.note")) { VisitNoteText(note) }
    }
    if (files.isEmpty()) return
    HLSectionHeader(localizedString("vaccinations.form.documents"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("vaccinations.detail.documents"), layout = HLCardLayout.rows) {
        for (file in files) {
            key(file.id) {
                val open = openRelated(RelatedLink(RelatedLink.Kind.document, recordID = file.id, label = file.title, date = file.date))
                if (open == null) ImagingFileRow(file, kind = DocumentKind.vaccination) else HlRowLink(open) { ImagingFileRow(file, kind = DocumentKind.vaccination) }
            }
        }
    }
}
// omitted: isEmbedded, HLColumnHeader: the dose beside its list, on a window wide enough for two; here every page stands alone
// inlined: RelatedRecordDestination: openRelated

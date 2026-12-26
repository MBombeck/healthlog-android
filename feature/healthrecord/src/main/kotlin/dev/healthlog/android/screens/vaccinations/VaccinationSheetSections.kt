package dev.healthlog.android.screens.vaccinations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.VaccinationBoosterOffer
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.screens.imaging.ImagingDocumentPickerScreen
import dev.healthlog.android.screens.imaging.ImagingFileRow
import dev.healthlog.android.screens.imaging.ImagingLinkedFile

/** The booster reminder in the form: off until the person turns it on, then the interval, starting at the usual one of the vaccine. A null [months] plans nothing. */
@Composable
fun VaccinationBoosterSection(offer: VaccinationBoosterOffer, months: Int?, onChange: (Int?) -> Unit) = Section(
    footer = if (months == null) null else { { Text(localizedString("vaccinations.booster.hint")) } },
) {
    HLSettingsToggleRow(
        localizedString("vaccinations.booster.remind"), description = null, isOn = months != null, onChange = { onChange(if (it) offer.months else null) },
        accessibilityID = "vaccinations.field.booster",
    )
    if (months != null) {
        HLFormPicker(
            localizedString("vaccinations.booster.interval"), months, { onChange(it) }, VaccinationBoosterOffer.monthChoices(including = offer.months),
            Modifier.testTag("vaccinations.field.boosterInterval"),
        ) { VaccinationsPresentation.interval(months = it) }
    }
}

/** The documents filed against a dose, as in the form of an imaging exam. The page of the vault reads [selected] while it is open. */
@Composable
fun VaccinationDocumentsSection(
    files: List<ImagingLinkedFile>,
    selected: () -> Set<String>,
    permissions: VaccinationPermissions,
    documents: DocumentsRepository,
    vault: DocumentsStore,
    unlink: (String) -> Unit,
    toggle: (ImagingLinkedFile, Boolean) -> Unit,
    upload: () -> Unit,
) = Section(header = { HLSectionHeader(localizedString("vaccinations.form.documents")) }) {
    val stack = LocalHlSheetStack.current
    for (file in files) {
        key(file.id) {
            val remove = HLDeleteAction.undoable { unlink(file.id) }
            HlSwipeDelete(remove) { row ->
                Row(row, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ImagingFileRow(file, kind = DocumentKind.vaccination) }
                    HLDeleteButton(HLDeleteButton.Form.remove, remove)
                }
            }
        }
    }
    if (permissions.canPickDocuments) {
        val title = localizedString("imaging.form.pick")
        HLSettingsActionRow(title, HLSettingsActionRow.Presents.push, Modifier.testTag("vaccinations.documents.pick")) {
            stack?.push(title) { ImagingDocumentPickerScreen(documents, vault, selected(), preferred = DocumentKind.vaccination, onToggle = toggle) }
        }
    }
    if (permissions.canUploadDocuments) {
        HLSettingsActionRow(localizedString("imaging.form.upload"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("vaccinations.documents.upload"), action = upload)
    }
}

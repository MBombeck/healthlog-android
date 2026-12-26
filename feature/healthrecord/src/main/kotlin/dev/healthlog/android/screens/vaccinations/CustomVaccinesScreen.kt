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
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.CustomVaccineWrite
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationBoosterOffer
import dev.healthlog.android.models.VaccinationLimit
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.VaccinationsStore

/**
 * The person's own vaccines: products the catalogue does not list. A page
 * inside the form of a dose. A removed one leaves its name on the doses that
 * carried it.
 */
@Composable
fun CustomVaccinesScreen(store: VaccinationsStore, permissions: VaccinationPermissions) {
    var editing by remember { mutableStateOf<CustomVaccineEditTarget?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { store.loadCustomVaccines() }
    HLForm(Modifier.testTag("vaccinations.custom")) {
        if (store.customVaccines.isEmpty()) {
            HlStateFreeArea {
                HLEmptyState(VaccinationsPresentation.symbol, localizedString("vaccinations.custom.empty"), message = localizedString("vaccinations.custom.description")) {
                    if (permissions.canAdd) {
                        HLButton(
                            localizedString("vaccinations.custom.add"), Modifier.testTag("vaccinations.custom.empty.add"), systemImage = "plus",
                            variant = HLButton.Variant.secondary,
                        ) { editing = CustomVaccineEditTarget.New }
                    }
                }
            }
        } else {
            Section(footer = { Text(localizedString("vaccinations.custom.description")) }) {
                for (vaccine in store.customVaccines) {
                    key(vaccine.id) { VaccineRow(vaccine, permissions.canManage, { editing = CustomVaccineEditTarget.Edit(vaccine) }) { error = store.deleteCustomVaccine(vaccine) } }
                }
            }
            if (permissions.canAdd) {
                HLLinkButton(localizedString("vaccinations.custom.add"), Modifier.testTag("vaccinations.custom.add"), systemImage = "plus", alignment = HLLinkButton.Alignment.leading) {
                    editing = CustomVaccineEditTarget.New
                }
            }
        }
        error?.takeIf { it.isNotEmpty() }?.let { Section { HLFormErrorText(it) } }
    }
    Sheet(editing, { editing = null }) { CustomVaccineSheet(store, it.vaccine) }
}

@Composable
private fun VaccineRow(vaccine: Vaccination.CustomVaccineRef, canManage: Boolean, edit: () -> Unit, delete: suspend () -> Unit) {
    val label = @Composable { modifier: Modifier ->
        HLRow(
            vaccine.name, modifier, detail = VaccinationsPresentation.protects(vaccine), accessory = if (canManage) HLRowAccessory.Chevron else HLRowAccessory.None,
            leading = { HLRowGlyph(VaccinationsPresentation.symbol) },
        )
    }
    if (!canManage) return label(Modifier)
    val question = HLDeleteAction.confirmed(localizedString("vaccinations.custom.deleteTitle"), localizedString("vaccinations.custom.deleteConfirm")) { delete() }
    HlRowActions(question, HLRowEdit(localizedString("Edit"), edit)) { row -> HLRowButton(edit, row.testTag("vaccinations.custom.row")) { label(Modifier) } }
}

/** Which own vaccine the sheet edits. */
sealed interface CustomVaccineEditTarget {
    val vaccine: Vaccination.CustomVaccineRef? get() = null

    data object New : CustomVaccineEditTarget
    data class Edit(override val vaccine: Vaccination.CustomVaccineRef) : CustomVaccineEditTarget
}

/** The `@State` of [CustomVaccineSheet] and its save. */
class CustomVaccineSheetState(private val store: VaccinationsStore, val vaccine: Vaccination.CustomVaccineRef?) {
    var name by mutableStateOf(vaccine?.name.orEmpty())
    var components by mutableStateOf(vaccine?.components.orEmpty().toSet())
    var seriesDoses by mutableStateOf(vaccine?.typicalSeriesDoses)
    var boosterMonths by mutableStateOf(vaccine?.boosterIntervalMonths)
    private val filing = RecordFiling<CustomVaccineWrite, Vaccination.CustomVaccineRef>()
    var saveError: String? by mutableStateOf(null)
        private set

    /** Those already chosen first. Fixed when the sheet opens, so a row never moves under the finger. */
    val diseases: List<Pair<String, String>> = components.let { chosen -> VaccineCatalog.antigensByName().sortedByDescending { it.first in chosen } }

    /** Null while a name or a disease is missing. */
    val write: CustomVaccineWrite? get() = CustomVaccineWrite.of(name = name, components = components, typicalSeriesDoses = seriesDoses, boosterIntervalMonths = boosterMonths)

    val isDirty: Boolean
        get() = name != vaccine?.name.orEmpty() || components != vaccine?.components.orEmpty().toSet() || seriesDoses != vaccine?.typicalSeriesDoses ||
            boosterMonths != vaccine?.boosterIntervalMonths

    fun toggle(slug: String) {
        components = if (slug in components) components - slug else components + slug
    }

    suspend fun save(): Boolean {
        saveError = store.saveCustomVaccine(vaccine?.id, write ?: return false, filing)
        return saveError == null
    }
}

/** Adds or changes one: the name and the diseases it protects against are needed, the length of the series and the interval of the booster are not. */
@Composable
fun CustomVaccineSheet(
    store: VaccinationsStore,
    vaccine: Vaccination.CustomVaccineRef?,
    state: CustomVaccineSheetState = remember { CustomVaccineSheetState(store, vaccine) },
) = with(state) {
    HLSheetScaffold(
        localizedString(if (vaccine == null) "vaccinations.custom.add" else "vaccinations.custom.editTitle"),
        action = if (vaccine == null) HLSheetAction.add(isEnabled = write != null) { save() } else HLSheetAction.save(isEnabled = write != null) { save() },
        isDirty = isDirty,
    ) {
        HLForm(Modifier.testTag("vaccinations.custom.sheet")) {
            Section {
                HLFormField(localizedString("vaccinations.custom.name")) {
                    TextField("", name, { name = VaccinationDraft.capped(it, at = CustomVaccineWrite.nameLimit) }, Modifier.testTag("vaccinations.custom.field.name"))
                }
                HLFormPicker(localizedString("vaccinations.form.seriesDoses"), seriesDoses, { seriesDoses = it }, listOf<Int?>(null) + VaccinationLimit.seriesDoses) { numberOrNone(it) }
                HLFormPicker(
                    localizedString("vaccinations.custom.booster"), boosterMonths, { boosterMonths = it },
                    listOf<Int?>(null) + VaccinationBoosterOffer.monthChoices(including = vaccine?.boosterIntervalMonths ?: 12),
                ) { months -> months?.let { VaccinationsPresentation.interval(months = it) } ?: localizedString("vaccinations.form.siteNone") }
            }
            Section(
                header = { HLSectionHeader(localizedString("vaccinations.custom.components")) }, footer = { Text(localizedString("vaccinations.custom.componentsHint")) },
            ) {
                for ((slug, disease) in diseases) {
                    key(slug) { HLChoiceRow(disease, isSelected = slug in components, mode = HLChoiceRow.Mode.multiple) { toggle(slug) } }
                }
            }
            saveError?.takeIf { it.isNotEmpty() }?.let { Section { HLFormErrorText(it) } }
        }
    }
}
// omitted: actions, HLTabHeaderActions, hlPageActions: a page inside a sheet has no bar of its own; the link under the list adds
// inlined: hlDeleteConfirmation: HlRowActions asks at the row
// inlined: hlCapped: the change of the field cuts
// inlined: hlFreeAreaListRow: HlStateFreeArea
// inlined: vaccinations_custom_title: the title of the page in VaccinationSheet

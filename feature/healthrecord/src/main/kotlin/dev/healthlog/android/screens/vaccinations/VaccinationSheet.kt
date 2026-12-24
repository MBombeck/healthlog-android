package dev.healthlog.android.screens.vaccinations

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationLimit
import dev.healthlog.android.models.VaccinationSite
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.stores.PractitionersStore
import dev.healthlog.android.stores.VaccinationsStore
import dev.healthlog.android.util.HLNumberFormat
import java.util.UUID
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The `@State` of [VaccinationSheet], its lists and its save. */
class VaccinationSheetState(private val store: VaccinationsStore, private val addressBook: PractitionersStore, val dose: Vaccination?) {
    var draft by mutableStateOf(VaccinationDraft.of(dose))
    val initial = draft
    private val attempt = CreateAttempt<VaccinationCreate>()

    /** Filed by an earlier try, with less than the form says now: from then on saving changes it. */
    private var filed: Vaccination? = null
    var saveError: String? by mutableStateOf(null)
        private set

    /** A dose with one of the rare fields shows them open. */
    var showAdvanced by mutableStateOf(dose?.seriesDoses != null || dose?.site != null)
    private val customVaccines: List<Vaccination.CustomVaccineRef> get() = store.customVaccines
    private val practitioners: List<Vaccination.Practitioner>
        get() = addressBook.entries.map { Vaccination.Practitioner(id = it.id, name = it.name, specialty = it.specialty, practice = it.practice) }

    /** Read once, so a dose that is saved meanwhile does not take the field out of the open form. */
    val expiryKey: String? = store.lotExpiryWriteKey()

    val isEditing: Boolean get() = dose != null

    val catalogChoices: List<Pair<String, String>>
        get() {
            val entries = VaccineCatalog.sortedByName()
            // A slug this app does not know stays a choice as it is.
            val slug = (initial.choice as? VaccinationDraft.Choice.Catalog)?.slug
            if (dose == null || slug == null || VaccineCatalog.isKnown(slug)) return entries
            return listOf(slug to VaccinationsPresentation.title(dose)) + entries
        }

    /** The person's own vaccines. The one of this dose stays when the read failed. */
    val ownChoices: List<Vaccination.CustomVaccineRef>
        get() {
            val own = dose?.customVaccine
            return if (own == null || customVaccines.any { it.id == own.id }) customVaccines else customVaccines + own
        }

    /** The address book. The practice of this dose stays when it is not on its first page. */
    val practitionerChoices: List<Vaccination.Practitioner>
        get() {
            val own = dose?.practitioner
            return if (own == null || practitioners.any { it.id == own.id }) practitioners else practitioners + own
        }

    /** A server without one of the lists only leaves it out. */
    suspend fun loadChoices() = coroutineScope {
        launch { store.loadCustomVaccines() }
        launch { addressBook.load() }
    }

    /** True when the dose went out and the sheet may close. */
    suspend fun save(): Boolean {
        saveError = null
        val existing = dose ?: filed
        val saved = if (existing != null) change(existing) else file()
        if (saved == null) saveError = store.lastError
        return saved != null
    }

    private suspend fun change(dose: Vaccination): Vaccination? =
        draft.patch(dose, expiryKey = expiryKey)?.let { store.update(dose, it, preview = preview(dose.id)) }

    private suspend fun file(): Vaccination? {
        val body = draft.createBody(expiryKey = expiryKey) ?: return null
        val created = store.create(body, preview = preview("pending-${UUID.randomUUID().toString().uppercase()}"), attempt = attempt) ?: return null
        if (attempt.filed == body) return created
        filed = created
        return change(created)
    }

    private fun preview(id: String): Vaccination =
        draft.preview(of = dose, id = id, customVaccines = ownChoices, practitioners = practitionerChoices, expiryKey = expiryKey)
}

/** Notes a dose or changes one: the vaccine, the day, dose and batch, a note; what few need waits behind "Advanced". */
@Composable
fun VaccinationSheet(
    store: VaccinationsStore,
    addressBook: PractitionersStore,
    dose: Vaccination?,
    state: VaccinationSheetState = remember { VaccinationSheetState(store, addressBook, dose) },
) = with(state) {
    LaunchedEffect(Unit) { loadChoices() }
    HLSheetScaffold(
        localizedString(if (isEditing) "vaccinations.editTitle" else "vaccinations.createTitle"),
        action = if (isEditing) HLSheetAction.save(isEnabled = draft.canSave) { save() } else HLSheetAction.add(isEnabled = draft.canSave) { save() },
        isDirty = draft != initial,
    ) {
        HLForm(Modifier.testTag("vaccinations.sheet")) {
            VaccineSection()
            DoseSection()
            Section {
                HLFormField(localizedString("vaccinations.form.note")) {
                    TextField(
                        "", draft.note, { draft = draft.copy(note = VaccinationDraft.capped(it, at = VaccinationLimit.note)) }, Modifier.testTag("vaccinations.field.note"),
                        growsVertically = true, minLines = 3, maxLines = 8,
                    )
                }
            }
            AdvancedSection()
            saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

@Composable
private fun VaccinationSheetState.VaccineSection() = Section(
    footer = if (draft.canSave) null else { { Text(localizedString("vaccinations.form.identityHint")) } },
) {
    VaccinePicker()
    HLFormField(localizedString("vaccinations.form.freeTextLabel")) {
        TextField(
            localizedString("vaccinations.form.freeTextPlaceholder"), draft.vaccineName,
            { draft = draft.copy(vaccineName = VaccinationDraft.capped(it, at = VaccinationLimit.vaccineName)) }, Modifier.testTag("vaccinations.field.name"),
        )
    }
    val range = VaccinationsPresentation.pickerRange()
    DatePicker(
        draft.day, { draft = draft.copy(day = it) }, Modifier.testTag("vaccinations.field.date"), displayedComponents = setOf(DatePickerComponent.date),
        earliest = range.start, latest = range.endInclusive,
    ) { HLRowTitle(localizedString("vaccinations.form.date")) }
}

/** `.pickerStyle(.navigationLink)`: the list is long, so it opens on a page of its own inside the sheet and closes with the choice. */
@Composable
private fun VaccinationSheetState.VaccinePicker() {
    val stack = LocalHlSheetStack.current
    val title = localizedString("vaccinations.form.catalogLabel")
    val chosen = when (val choice = draft.choice) {
        VaccinationDraft.Choice.None -> localizedString("vaccinations.form.catalogNone")
        is VaccinationDraft.Choice.Catalog -> catalogChoices.firstOrNull { it.first == choice.slug }?.second ?: choice.slug
        is VaccinationDraft.Choice.Custom -> ownChoices.firstOrNull { it.id == choice.id }?.name ?: ""
    }
    HLSettingsActionRow(title, HLSettingsActionRow.Presents.push, Modifier.testTag("vaccinations.field.vaccine"), trailing = { HLSettingsRowValueText(chosen) }) {
        stack?.push(title) { VaccineChoices { stack.pop() } }
    }
}

@Composable
private fun VaccinationSheetState.VaccineChoices(close: () -> Unit) = HLForm {
    val choose = { choice: VaccinationDraft.Choice ->
        draft = draft.copy(choice = choice)
        close()
    }
    Section { ChoiceRow(localizedString("vaccinations.form.catalogNone"), draft.choice == VaccinationDraft.Choice.None) { choose(VaccinationDraft.Choice.None) } }
    val own = ownChoices
    if (own.isNotEmpty()) {
        Section(header = { HLSectionHeader(localizedString("vaccinations.custom.title")) }) {
            for (vaccine in own) {
                val choice = VaccinationDraft.Choice.Custom(vaccine.id)
                key(vaccine.id) { ChoiceRow(vaccine.name, draft.choice == choice) { choose(choice) } }
            }
        }
    }
    Section(header = if (own.isEmpty()) null else { { HLSectionHeader(localizedString("vaccinations.custom.catalogGroup")) } }) {
        for ((slug, name) in catalogChoices) {
            val choice = VaccinationDraft.Choice.Catalog(slug)
            key(slug) { ChoiceRow(name, draft.choice == choice) { choose(choice) } }
        }
    }
}

/** A line of a list to pick from, with the check at the chosen one. */
@Composable
private fun ChoiceRow(title: String, isChosen: Boolean, action: () -> Unit) = HLRowButton(action, Modifier.semantics { selected = isChosen }) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = HLLayout.rowMinHeight), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), Font.hlBody, HLText.primary)
        if (isChosen) Image("checkmark", font = Font.hlBody.weight(Font.Weight.semibold), foregroundStyle = HLText.primary)
    }
}

@Composable
private fun VaccinationSheetState.DoseSection() = Section {
    HLFormPicker(
        localizedString("vaccinations.form.doseNumber"), draft.doseNumber, { draft = draft.copy(doseNumber = it) }, listOf<Int?>(null) + VaccinationLimit.doseNumber,
        Modifier.testTag("vaccinations.field.doseNumber"),
    ) { numberOrNone(it) }
    HLFormField(localizedString("vaccinations.form.lot")) {
        TextField(
            "", draft.lotNumber, { draft = draft.copy(lotNumber = VaccinationDraft.capped(it, at = VaccinationLimit.lotNumber)) },
            Modifier.testTag("vaccinations.field.lot"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
    }
    if (expiryKey != null) {
        HLSettingsToggleRow(
            localizedString("vaccinations.form.lotExpiry"), description = null, isOn = draft.lotExpiry != null,
            onChange = { draft = draft.copy(lotExpiry = if (it) initial.lotExpiry ?: draft.day else null) }, accessibilityID = "vaccinations.field.hasLotExpiry",
        )
        draft.lotExpiry?.let { expiry ->
            val range = VaccinationsPresentation.expiryRange()
            DatePicker(
                expiry, { draft = draft.copy(lotExpiry = it) }, Modifier.testTag("vaccinations.field.lotExpiry"),
                displayedComponents = setOf(DatePickerComponent.date), earliest = range.start, latest = range.endInclusive,
            ) { HLRowTitle(localizedString("vaccinations.form.lotExpiryDate")) }
        }
    }
    val people = practitionerChoices
    if (people.isNotEmpty()) {
        HLFormPicker(
            localizedString("vaccinations.form.practitioner"), draft.practitionerId, { draft = draft.copy(practitionerId = it) },
            listOf<String?>(null) + people.map { it.id }, Modifier.testTag("vaccinations.field.practitioner"),
            detail = { id -> people.firstOrNull { it.id == id }?.let(::practitionerLabel)?.second },
        ) { id -> people.firstOrNull { it.id == id }?.let { practitionerLabel(it)?.first ?: "" } ?: localizedString("vaccinations.form.siteNone") }
    }
}

/** The doctor, and the practice as the menu's second line: the words the page of a dose shows. The closed row has room for the first. */
private fun practitionerLabel(person: Vaccination.Practitioner): Pair<String, String?>? =
    VaccinationsPresentation.practitionerLines(name = person.name, practice = person.practice)

@Composable
private fun numberOrNone(number: Int?): String =
    number?.let { HLNumberFormat.decimal(it.toDouble(), fractionDigits = 0) } ?: localizedString("vaccinations.form.siteNone")

/** The length of the series and the site. */
@Composable
private fun VaccinationSheetState.AdvancedSection() = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    HLLinkButton(localizedString("Advanced"), Modifier.testTag("vaccinations.advanced"), isExpanded = showAdvanced) { showAdvanced = !showAdvanced }
    AnimatedVisibility(
        showAdvanced,
        enter = fadeIn(hlAnimation(swiftUISmooth(0.2))) + expandVertically(hlAnimation(swiftUISmooth(0.2))),
        exit = fadeOut(hlAnimation(swiftUISmooth(0.2))) + shrinkVertically(hlAnimation(swiftUISmooth(0.2))),
    ) {
        Section(Modifier.padding(top = HLLayout.cardGap)) {
            HLFormPicker(
                localizedString("vaccinations.form.seriesDoses"), draft.seriesDoses, { draft = draft.copy(seriesDoses = it) },
                listOf<Int?>(null) + VaccinationLimit.seriesDoses, Modifier.testTag("vaccinations.field.seriesDoses"),
            ) { numberOrNone(it) }
            HLFormPicker(
                localizedString("vaccinations.form.site"), draft.site, { draft = draft.copy(site = it) },
                listOf<VaccinationSite?>(null) + VaccinationSite.entries, Modifier.testTag("vaccinations.field.site"),
            ) { it?.label ?: localizedString("vaccinations.form.siteNone") }
        }
    }
}

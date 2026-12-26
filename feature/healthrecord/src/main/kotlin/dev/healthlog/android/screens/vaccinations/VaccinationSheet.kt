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
import dev.healthlog.android.designsystem.LocalVisitSlots
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.SeriesPractitioner
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationBoosterOffer
import dev.healthlog.android.models.VaccinationBoosterPlan
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationLimit
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.models.VaccinationSite
import dev.healthlog.android.models.documents.DocumentUploadPreset
import dev.healthlog.android.screens.documents.DocumentIntake
import dev.healthlog.android.screens.documents.DocumentUploadSheet
import dev.healthlog.android.screens.imaging.ImagingLinkedFile
import dev.healthlog.android.screens.imaging.ImagingSheetUploads
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.VaccinationsStore
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task
import java.util.UUID

/** The `@State` of [VaccinationSheet], its lists and its save. */
class VaccinationSheetState(private val container: AppContainer, val dose: Vaccination?, val permissions: VaccinationPermissions) {
    val store: VaccinationsStore = container.vaccinationsStore
    var draft by mutableStateOf(VaccinationDraft.of(dose))
    var initial by mutableStateOf(draft)
        private set
    private val filing = RecordFiling<VaccinationCreate, Vaccination>()

    /** The booster reminder to plan with the dose, in months. */
    var boosterMonths: Int? by mutableStateOf(null)

    /** The documents filed so far. Null until an edit has read them: then the form neither shows nor touches them. */
    private var filed: List<String>? by mutableStateOf(if (dose == null) emptyList() else null)

    /** The files picked or uploaded here, by id. */
    private var added: Map<String, ImagingLinkedFile> by mutableStateOf(emptyMap())
    private var uploads by mutableStateOf(ImagingSheetUploads())
    private var hasLeft = false
    var showUpload by mutableStateOf(false)
    var saveError: String? by mutableStateOf(null)
        private set

    /** A dose with one of the rare fields shows them open. */
    var showAdvanced by mutableStateOf(dose?.seriesDoses != null || dose?.site != null)
    private val customVaccines: List<Vaccination.CustomVaccineRef> get() = store.customVaccines
    private val practitioners: List<Vaccination.Practitioner>
        get() = container.practitionersStore.entries.map { Vaccination.Practitioner(id = it.id, name = it.name, specialty = it.specialty, practice = it.practice) }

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

    val isDirty: Boolean get() = draft != initial || boosterMonths != null || !uploads.isEmpty

    /** Another vaccine has another interval, or none. */
    fun choose(choice: VaccinationDraft.Choice) {
        if (choice != draft.choice) boosterMonths = null
        draft = draft.copy(choice = choice)
    }

    /** The reminder the picked vaccine can carry. */
    val offer: VaccinationBoosterOffer?
        get() {
            if (!permissions.canPlanBooster) return null
            return VaccinationBoosterOffer.resolve(slug = draft.slug, custom = draft.customId?.let { id -> ownChoices.firstOrNull { it.id == id } }, renewals = store.renewals)
        }

    val showsDocuments: Boolean
        get() = filed != null && container.moduleGate.isEnabled(ModuleKey.inboundDocuments) &&
            (permissions.canPickDocuments || permissions.canUploadDocuments || linkedFiles.isNotEmpty())

    /** Those the sheet can name, in the order they were linked. A hidden one stays filed. */
    val linkedFiles: List<ImagingLinkedFile>
        get() {
            val own = VaccinationsPresentation.files(dose?.let { store.documents[it.id] }).associateBy { it.id }
            return draft.documentIds.mapNotNull { own[it] ?: added[it] }
        }

    fun toggle(file: ImagingLinkedFile, isOn: Boolean) {
        if (isOn) added = added + (file.id to file)
        draft = if (isOn) draft.link(file.id) else draft.unlink(file.id)
    }

    /** The file goes with the day of the dose. One that arrives after the form is gone belongs to nothing. */
    val uploadTarget: DocumentIntake.Target
        get() {
            val day = draft.dayKey()
            return DocumentIntake.Target(preset = DocumentUploadPreset.vaccination(day)) { stored ->
                uploads = uploads.note(stored)
                if (hasLeft) return@Target cleanUp(keeping = emptyList())
                if (stored.id !in added) added = added + (stored.id to ImagingLinkedFile(stored.id, label = null, date = day))
                draft = draft.link(stored.id)
            }
        }

    /** A server without own vaccines, or a failed read, leaves the picker to what the dose names already. */
    suspend fun loadChoices() = store.loadCustomVaccines()

    /** The list leaves the documents of a dose out, so an edit reads them first. */
    suspend fun loadDocuments() {
        if (dose == null || filed != null) return
        store.refresh(dose.id)
        val ids = store.documents[dose.id]?.map { it.id } ?: return
        draft = draft.adoptDocuments(ids)
        initial = initial.adoptDocuments(ids)
        filed = ids
    }

    /** The sheet is thrown away: every file uploaded here goes. */
    fun discardUploads() {
        hasLeft = true
        cleanUp(keeping = emptyList())
    }

    /** Runs past the close of the sheet. */
    private fun cleanUp(keeping: List<String>) {
        val ids = uploads.leftBehind(keeping)
        uploads = ImagingSheetUploads()
        if (ids.isEmpty()) return
        Task {
            ImagingSheetUploads.trash(ids, using = container.bodyData.documentsRepo)
            container.documentsStore.load()
        }
    }

    /** True when the dose went out and the sheet may close. */
    suspend fun save(): Boolean {
        saveError = null
        // Once the dose is saved its antigen may have a plan; what the form offered counts.
        val offered = offer != null
        val saved = if (dose != null) {
            change(dose)
        } else {
            draft.createBody(expiryKey = expiryKey)?.let { body ->
                filing.save(body, create = { sent, attempt -> store.create(sent, preview = preview("pending-${UUID.randomUUID().toString().uppercase()}"), attempt = attempt) }, amend = ::change)
            }
        }
        if (saved == null) {
            saveError = store.lastError
            return false
        }
        cleanUp(keeping = draft.documentIds)
        val months = boosterMonths
        if (offered && months != null) {
            // The dose is saved either way; a failure shows on the list.
            store.planBooster(saved, VaccinationBoosterPlan.of(intervalMonths = months, label = VaccinationsPresentation.boosterLabel(saved)))
        }
        return true
    }

    /** What the form changed on a dose the server has. */
    private suspend fun change(dose: Vaccination): Vaccination? =
        draft.patch(dose, expiryKey = expiryKey, documents = filed)?.let { store.update(dose, it, preview = preview(dose.id)) }

    private fun preview(id: String): Vaccination =
        draft.preview(of = dose, id = id, customVaccines = ownChoices, practitioners = practitioners, expiryKey = expiryKey)
}

/** Notes a dose or changes one: the vaccine, the day, dose and batch, a note; what few need waits behind "Advanced". */
@Composable
fun VaccinationSheet(
    container: AppContainer,
    dose: Vaccination?,
    permissions: VaccinationPermissions,
    state: VaccinationSheetState = remember { VaccinationSheetState(container, dose, permissions) },
) = with(state) {
    LaunchedEffect(Unit) { loadChoices() }
    LaunchedEffect(Unit) { loadDocuments() }
    HLSheetScaffold(
        localizedString(if (isEditing) "vaccinations.editTitle" else "vaccinations.createTitle"),
        action = if (isEditing) HLSheetAction.save(isEnabled = draft.canSave) { save() } else HLSheetAction.add(isEnabled = draft.canSave) { save() },
        isDirty = isDirty, onClose = ::discardUploads,
    ) {
        HLForm(Modifier.testTag("vaccinations.sheet")) {
            VaccineSection()
            DoseSection()
            Section {
                HLFormField(localizedString("vaccinations.form.note")) {
                    TextField(
                        localizedString("Optional"), draft.note, { draft = draft.copy(note = VaccinationDraft.capped(it, at = VaccinationLimit.note)) }, Modifier.testTag("vaccinations.field.note"),
                        growsVertically = true, minLines = 2, maxLines = 8,
                    )
                }
            }
            offer?.let { VaccinationBoosterSection(it, boosterMonths) { months -> boosterMonths = months } }
            if (showsDocuments) {
                VaccinationDocumentsSection(
                    linkedFiles, selected = { draft.documentIds.toSet() }, permissions, container.bodyData.documentsRepo, container.documentsStore, unlink = { draft = draft.unlink(it) }, toggle = ::toggle,
                    upload = { showUpload = true },
                )
            }
            AdvancedSection()
            saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
    Sheet(showUpload, { showUpload = false }) { DocumentUploadSheet(container, remember { uploadTarget }) }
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
    val pick = { choice: VaccinationDraft.Choice ->
        choose(choice)
        close()
    }
    Section { ChoiceRow(localizedString("vaccinations.form.catalogNone"), draft.choice == VaccinationDraft.Choice.None) { pick(VaccinationDraft.Choice.None) } }
    val own = ownChoices
    if (own.isNotEmpty()) {
        Section(header = { HLSectionHeader(localizedString("vaccinations.custom.title")) }) {
            for (vaccine in own) {
                val choice = VaccinationDraft.Choice.Custom(vaccine.id)
                key(vaccine.id) { ChoiceRow(vaccine.name, draft.choice == choice) { pick(choice) } }
            }
        }
    }
    Section(header = if (own.isEmpty()) null else { { HLSectionHeader(localizedString("vaccinations.custom.catalogGroup")) } }) {
        for ((slug, name) in catalogChoices) {
            val choice = VaccinationDraft.Choice.Catalog(slug)
            key(slug) { ChoiceRow(name, draft.choice == choice) { pick(choice) } }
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
    val own = dose?.practitioner?.let { SeriesPractitioner(it.id, it.name, it.specialty, it.practice) }
    LocalVisitSlots.current?.practitionerRow?.invoke(localizedString("vaccinations.form.practitioner"), { draft.practitionerId }, own, {}) { draft = draft.copy(practitionerId = it) }
}

@Composable
internal fun numberOrNone(number: Int?): String =
    number?.let { HLNumberFormat.decimal(it.toDouble(), fractionDigits = 0) } ?: localizedString("vaccinations.form.siteNone")

/** The length of the series, the site and the person's own vaccines. */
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
            if (permissions.canAdd) {
                val stack = LocalHlSheetStack.current
                val own = localizedString("vaccinations.custom.title")
                HLSettingsActionRow(own, HLSettingsActionRow.Presents.push, Modifier.testTag("vaccinations.custom.open")) { stack?.push(own) { CustomVaccinesScreen(store, permissions) } }
            }
        }
    }
}

// inlined: PractitionerPickerRow: LocalVisitSlots.practitionerRow, the row stands in another module

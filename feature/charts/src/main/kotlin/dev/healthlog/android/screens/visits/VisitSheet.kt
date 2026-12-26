package dev.healthlog.android.screens.visits

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.EncounterSeriesRef
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.SeriesPractitioner
import dev.healthlog.android.models.TreatmentSeriesCapability
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitChoices
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitLimit
import dev.healthlog.android.models.VisitLinks
import dev.healthlog.android.models.VisitServerSupport
import dev.healthlog.android.models.VisitSide
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.VisitsStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull

/** What the sheet of a visit opens on. */
sealed interface VisitSheetTarget {
    /** In a treatment series when it is added from one. */
    data class New(val seriesId: String? = null, val kind: String? = null) : VisitSheetTarget
    data class Edit(val id: String) : VisitSheetTarget
}

/**
 * Adding and changing a visit. An edit starts from the visit as the server has
 * it now, with everything filed against it, so a save never takes off what was
 * filed since the list was read.
 */
@Composable
fun VisitSheet(container: AppContainer, target: VisitSheetTarget) {
    when (target) {
        is VisitSheetTarget.New -> VisitForm(remember { VisitFormState(container, null, VisitDraft.new(target.seriesId, target.kind)) })
        is VisitSheetTarget.Edit -> {
            var opened: Visit? by remember { mutableStateOf(null) }
            var hasFailed by remember { mutableStateOf(false) }
            val load = suspend {
                hasFailed = false
                opened = VisitSheet.editable(container.visitsStore.fresh(target.id))
                hasFailed = opened == null
            }
            val visit = opened
            if (visit != null) return VisitForm(remember { VisitFormState(container, visit, VisitDraft.of(visit)) })
            LaunchedEffect(target) { load() }
            HLSheetScaffold(localizedString("visit.form.editTitle")) { HLForm { if (hasFailed) HLAsyncListErrorRow(load) else HLAsyncListSkeletonRows() } }
        }
    }
}

object VisitSheet {
    /** Once its links are known, and on a server that names every related record those too: the medications stand there. */
    fun editable(visit: Visit?, related: Boolean = VisitServerSupport.related()): Visit? = visit?.takeIf { it.links != null && (it.related != null || !related) }
}

/** The form and its saving. A retry after a lost answer files a new visit once, also when more was typed in between. */
internal class VisitFormState(val container: AppContainer, visit: Visit?, val initial: VisitDraft) {
    val store: VisitsStore = container.visitsStore
    val isEditing: Boolean = visit != null

    // Read once, so an answer that arrives meanwhile moves no field.
    val knowsProcedures = VisitServerSupport.procedures()
    private val knowsRelated = VisitServerSupport.related()

    /** As the server has it; null until a new one is saved. */
    var saved: Visit? by mutableStateOf(visit)
        private set
    var draft by mutableStateOf(initial)
    var saveError: String? by mutableStateOf(null)
        private set
    private var series: List<TreatmentSeriesDTO> by mutableStateOf(emptyList())
    private val attempt = CreateAttempt<VisitCreate>()

    /** The statuses, a newer one of the visit kept. */
    val statuses: List<String> get() = if (initial.status in VisitChoices.statuses) VisitChoices.statuses else VisitChoices.statuses + initial.status
    val seriesChoices: List<VisitSeriesChoice> get() = VisitSeriesChoice.options(series, saved?.series, draft.seriesId)
    val families: List<VisitLinkFamily>
        get() = VisitLinkFamily.entries.filter { container.moduleGate.isEnabled(it.module) && it.isAllowed(container.visitPermissions, knowsRelated) }

    /** Only on a server known to have series: an older one refuses the key. */
    suspend fun loadSeries() {
        if (TreatmentSeriesCapability.isAvailable()) tryOrNull { TreatmentSeriesRepository(container.api).list() }?.let { series = it }
    }

    /** True when everything went out and the sheet may close. */
    suspend fun save(): Boolean {
        saveError = null
        if (!isEditing) draft = draft.copy(status = VisitDraft.derivedStatus(draft.occurredAt))
        val filed = saved?.relatedIDs(RelatedLink.Kind.medication).orEmpty()
        val answer = send()
        if (answer == null) {
            saveError = store.lastError
            dropMissingSeries()
            return false
        }
        // The answer of a write names no related records: what went out is what stands.
        fun targets(ids: List<String>) = ids.map { VisitLinks.Target(id = it) }
        saved = answer.adopting(saved).copy(links = VisitLinks(targets(draft.documentIds), targets(draft.labResultIds), targets(draft.episodeIds)))
        val change = draft.medicationChange(filed)
        if (!store.linkMedications(change.added, removing = change.removed, answer.id)) {
            // The visit stands; a second try sends the rest.
            saveError = store.lastError
            return false
        }
        store.refresh(answer.id)
        return true
    }

    /** An earlier try that had landed after all stands as it was sent then: what changed since follows as an edit. */
    private suspend fun send(): Visit? {
        saved?.let { return store.update(it, draft.patch(it)) }
        val body = draft.createBody()
        val created = store.create(body, attempt) ?: return null
        if (attempt.filed == body) return created
        saved = created
        return store.update(created, draft.patch(created))
    }

    /** A series deleted elsewhere: the choice goes, so the next save can land. */
    private suspend fun dropMissingSeries() {
        if (store.lastError != localized("series.notFound")) return
        loadSeries()
        if (series.none { it.id == draft.seriesId }) draft = draft.copy(seriesId = null)
    }
}

/** The time, who it is with and its kind lead. The outcome comes once the visit is no longer ahead. */
@Composable
private fun VisitForm(state: VisitFormState) {
    LaunchedEffect(state) { state.loadSeries() }
    val action = if (state.isEditing) HLSheetAction.save { state.save() } else HLSheetAction.add { state.save() }
    HLSheetScaffold(
        localizedString(if (state.isEditing) "visit.form.editTitle" else "visit.form.createTitle"), action = action, isDirty = state.draft != state.initial, onClose = state.store::clearError,
    ) {
        HLForm(Modifier.testTag("visits.sheet")) {
            state.VisitSection()
            state.NotesSection()
            val families = state.families
            if (families.isNotEmpty()) VisitLinksSection(state.container, families, { state.draft }) { state.draft = it }
            state.saveError?.let { HLFormErrorText(it, Modifier.testTag("visits.form.error")) }
        }
    }
}

@Composable
private fun VisitFormState.VisitSection() = Section {
    val range = VisitsPresentation.pickerRange(initial.occurredAt)
    DatePicker(draft.occurredAt, { draft = draft.copy(occurredAt = it) }, Modifier.testTag("visits.form.date"), earliest = range.start, latest = range.endInclusive) { HLRowTitle(localizedString("visit.form.date")) }
    if (isEditing) {
        HLFormPicker(localizedString("visit.form.status"), draft.status, { draft = draft.copy(status = it) }, statuses, Modifier.testTag("visits.form.status")) { VisitsPresentation.statusName(it) ?: it }
    }
    val current = saved?.practitioner?.let { person -> person.id?.let { SeriesPractitioner(it, person.name, person.specialty, person.practice) } }
    PractitionerPickerRow(container, localizedString("vaccinations.form.practitioner"), { draft.practitionerId }, current) { draft = draft.copy(practitionerId = it) }
    HLFormPicker(
        localizedString("visit.form.kind"), draft.kind, { draft = draft.copy(kind = it) }, VisitChoices.kinds(keeping = initial.kind, procedures = knowsProcedures), Modifier.testTag("visits.form.kind"),
    ) { VisitsPresentation.kindName(it) }
    val choices = seriesChoices
    if (choices.isNotEmpty()) {
        HLFormPicker(
            localizedString("series.form.series"), draft.seriesId, { draft = draft.copy(seriesId = it) }, listOf<String?>(null) + choices.map { it.id }, Modifier.testTag("visits.form.series"),
        ) { id -> choices.firstOrNull { it.id == id }?.title ?: localizedString("series.form.seriesNone") }
    }
    if (knowsProcedures && draft.showsBodySite) {
        HLFormField(localizedString("visits.field.bodySite")) {
            TextField(
                "", draft.bodySite, { draft = draft.copy(bodySite = VisitDraft.capped(it, VisitLimit.bodySite)) }, Modifier.testTag("visits.form.bodySite"),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
        }
        HLFormPicker(localizedString("imaging.form.side"), draft.laterality, { draft = draft.copy(laterality = it) }, listOf<VisitSide?>(null) + VisitSide.entries, Modifier.testTag("visits.form.side")) {
            it?.let(VisitsPresentation::sideName) ?: localizedString("imaging.form.sideNone")
        }
    }
}

@Composable
private fun VisitFormState.NotesSection() = Section {
    Note("visits.field.reason", draft.reason, VisitLimit.reason, "visits.form.reason") { draft = draft.copy(reason = it) }
    if (!draft.isPlanned(isEditing) || VisitDraft.cleaned(draft.outcome) != null) {
        Note("visits.field.outcome", draft.outcome, VisitLimit.outcome, "visits.form.outcome") { draft = draft.copy(outcome = it) }
    }
}

@Composable
private fun Note(key: String, text: String, limit: Int, tag: String, onChange: (String) -> Unit) = HLFormField(localizedString(key)) {
    TextField(
        localizedString("Optional"), text, { onChange(VisitDraft.capped(it, limit)) }, Modifier.testTag(tag), growsVertically = true, minLines = 2, maxLines = 12,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
    )
}

/** One series in the picker. */
data class VisitSeriesChoice(val id: String, val title: String) {
    companion object {
        /** In the order of the server, and the visit's own one should it be missing there. */
        fun options(series: List<TreatmentSeriesDTO>, keeping: EncounterSeriesRef?, chosen: String?): List<VisitSeriesChoice> {
            val listed = series.map { VisitSeriesChoice(it.id, VisitsPresentation.seriesTitle(it.title)) }
            if (keeping == null || keeping.id != chosen || listed.any { it.id == keeping.id }) return listed
            return listOf(VisitSeriesChoice(keeping.id, VisitsPresentation.seriesTitle(keeping.title))) + listed
        }
    }
}

// inlined: permissions, VisitPermissions.current: visitPermissions of the container
// inlined: measuredHeight, hlFormSheetHeight: the form scrolls in a sheet of its size

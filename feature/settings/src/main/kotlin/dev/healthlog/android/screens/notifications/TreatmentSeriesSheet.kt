package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Stepper
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.TreatmentSeriesDraft
import dev.healthlog.android.models.TreatmentSeriesKind
import dev.healthlog.android.models.TreatmentSeriesRefusal
import dev.healthlog.android.models.TreatmentSeriesWrite
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

object TreatmentSeriesSheet {
    /** Three months, the time a prescription often holds. */
    fun defaultValidUntil(from: Instant, calendar: Calendar = Calendar.current): Instant = from.atZone(calendar.timeZone).plusMonths(3).toInstant()
}

/** The `@State` of the form, and what it writes. */
class TreatmentSeriesSheetState(
    private val repository: TreatmentSeriesRepository,
    val editing: TreatmentSeriesDTO?,
    /** The server takes several conditions. Asked once, so that the form does not change under a hand. */
    val multipleConditions: Boolean,
) {
    val baseline = TreatmentSeriesDraft.of(editing)
    var draft by mutableStateOf(baseline)
    var saveError: String? by mutableStateOf(null)
        private set
    var conditions: List<IllnessEpisodeDTO> by mutableStateOf(emptyList())
    private val filing = RecordFiling<TreatmentSeriesWrite, TreatmentSeriesDTO>()

    /** Null when it did not go through, then [saveError] says so. */
    suspend fun save(): TreatmentSeriesDTO? {
        saveError = null
        if (editing != null) return amend(editing)
        return filing.save(
            draft.createBody(multipleConditions = multipleConditions),
            create = { body, attempt -> finish { attempt.send(body) { sent, key -> repository.create(sent, key) } } },
            amend = ::amend,
        )
    }

    /** Nothing changed is nothing sent. */
    private suspend fun amend(landed: TreatmentSeriesDTO): TreatmentSeriesDTO? {
        val patch = draft.patch(landed, multipleConditions = multipleConditions)
        return if (patch.isEmpty) landed else finish { repository.update(landed.id, patch) }
    }

    private suspend fun finish(write: suspend () -> TreatmentSeriesDTO): TreatmentSeriesDTO? = try {
        write()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        saveError = localized(if (TreatmentSeriesRefusal.isConditionNotFound(error)) "series.conditionNotFound" else "series.saveFailed")
        null
    }
}

/** A new series, or one to correct. */
@Composable
fun TreatmentSeriesSheet(
    repository: TreatmentSeriesRepository,
    editing: TreatmentSeriesDTO?,
    episodes: suspend () -> List<IllnessEpisodeDTO>,
    onSaved: (TreatmentSeriesDTO) -> Unit,
) {
    val state = remember { TreatmentSeriesSheetState(repository, editing, ServerFeatureKeys.isOpen(ServerFeatureKey.treatmentSeriesConditions)) }
    LaunchedEffect(state) { tryOrNull { episodes() }?.let { state.conditions = it } }
    val save: suspend () -> Boolean = { state.save()?.also(onSaved) != null }
    HLSheetScaffold(
        if (editing != null) TreatmentSeriesWording.title(editing.title) else localizedString("series.createTitle"),
        action = if (editing != null) HLSheetAction.save(isEnabled = state.draft.isValid, save) else HLSheetAction.add(isEnabled = state.draft.isValid, save),
        isDirty = state.draft != state.baseline,
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("series.form.title")) }) {
                TextField(localizedString("series.form.titlePlaceholder"), state.draft.title, { state.draft = state.draft.copy(title = it) }, Modifier.fillMaxWidth().testTag("series.form.title"))
            }
            state.CountSection()
            state.WhenSection()
            state.ConditionsSection()
            Section(header = { HLSectionHeader(localizedString("series.form.note")) }) {
                TextField(
                    localizedString("series.form.note"), state.draft.note, { state.draft = state.draft.copy(note = it) }, Modifier.fillMaxWidth().testTag("series.form.note"),
                    growsVertically = true, minLines = 2, maxLines = 5,
                )
            }
            state.saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

@Composable
private fun TreatmentSeriesSheetState.CountSection() = Section {
    HLSettingsToggleRow(
        localizedString("series.form.openEnded"), null, draft.plannedSessions == null,
        { draft = draft.copy(plannedSessions = if (it) null else baseline.plannedSessions ?: 6) }, accessibilityID = "series.form.openEnded",
    )
    draft.plannedSessions?.let { planned ->
        Stepper(planned, TreatmentSeriesDraft.plannedRange, { draft = draft.copy(plannedSessions = it) }, Modifier.testTag("series.form.planned")) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                HLRowTitle(localizedString("series.form.plannedSessions"), Modifier.weight(1f))
                Text(HLValueFormat.number(planned.toDouble(), fractionDigits = 0..0), HLTextRole.rowValue)
            }
        }
    }
    HLFormPicker(localizedString("visit.form.kind"), draft.kind, { draft = draft.copy(kind = it) }, TreatmentSeriesKind.all, Modifier.testTag("series.form.kind")) {
        TreatmentSeriesWording.kind(it)
    }
}

@Composable
private fun TreatmentSeriesSheetState.WhenSection() = Section {
    val day = setOf(DatePickerComponent.date)
    DatePicker(draft.startsOn, { draft = draft.copy(startsOn = it) }, Modifier.testTag("series.form.startsOn"), day) { HLRowTitle(localizedString("series.form.startsOn")) }
    HLSettingsToggleRow(
        localizedString("series.form.validUntil"), null, draft.validUntil != null,
        { draft = draft.copy(validUntil = if (it) baseline.validUntil ?: TreatmentSeriesSheet.defaultValidUntil(draft.startsOn) else null) },
        accessibilityID = "series.form.hasValidUntil",
    )
    draft.validUntil?.let { until ->
        DatePicker(until, { draft = draft.copy(validUntil = it) }, Modifier.testTag("series.form.validUntil"), day, earliest = draft.startsOn) {
            HLRowTitle(localizedString("series.form.validUntil"))
        }
    }
}

/** One of the illnesses, or as many as belong to it where the server takes several. */
@Composable
private fun TreatmentSeriesSheetState.ConditionsSection() {
    if (conditions.isEmpty()) return
    if (!multipleConditions) {
        Section {
            HLFormPicker(
                localizedString("series.condition"), draft.episodeId, { draft = draft.copy(episodeId = it) }, listOf<String?>(null) + conditions.map { it.id },
                Modifier.testTag("series.form.condition"),
            ) { id -> conditions.firstOrNull { it.id == id }?.label ?: localizedString("series.form.seriesNone") }
        }
        return
    }
    Section(header = { HLSectionHeader(localizedString("Conditions")) }) {
        for (episode in conditions) {
            key(episode.id) {
                HLChoiceRow(
                    episode.label, modifier = Modifier.testTag("series.form.condition.${episode.id}"), isSelected = episode.id in draft.episodeIds, mode = HLChoiceRow.Mode.multiple,
                ) { draft = draft.togglingCondition(episode.id) }
            }
        }
    }
}

// omitted: peopleSection: who orders and who gives it are picked from the address book, which comes with the visits. A series that names them keeps them
// omitted: titleFocused, focusDelay: a field that takes the keyboard by itself covers half the form on Android
// inlined: loadChoices, report, conditionsSection: in the sheet

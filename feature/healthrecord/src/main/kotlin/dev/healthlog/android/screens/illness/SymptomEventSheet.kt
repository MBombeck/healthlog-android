package dev.healthlog.android.screens.illness

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPageClose
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.HlDiscardGuard
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomEpisodeLink
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.models.SymptomEventPatch
import dev.healthlog.android.models.SymptomPicks
import dev.healthlog.android.models.SymptomUsage
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.prefixCharacters
import java.time.Instant
import kotlinx.coroutines.CancellationException

object SymptomEventSheet {
    sealed interface Mode {
        data class Create(val definitions: List<SymptomDefinition>) : Mode
        data class Edit(val event: SymptomEvent, val label: String?) : Mode
    }

    const val noteLimit = 500

    /** The check mark; the tests find the save by it. */
    const val saveIdentifier = "symptoms.edit.save"

    /** What leaving the page would lose. */
    data class Draft(
        val definitionId: String?,
        val intensity: Int?,
        val occurredAt: Instant,
        val episodeId: String?,
        val note: String,
        /** Only while noting something new. */
        val picks: SymptomPicks = SymptomPicks(),
    )

    /** What going back does: the rule of every form. */
    fun backStep(initial: Draft, current: Draft, isWorking: Boolean): HLSheetBar.CloseStep =
        HLSheetBar.closeStep(isDirty = initial != current, isBusy = isWorking)

    /** Whether the back button gives way to the one that asks. */
    fun holdsBack(initial: Draft, current: Draft, isWorking: Boolean): Boolean = backStep(initial, current, isWorking) != HLSheetBar.CloseStep.leaves

    /** The list, with the episode the page was opened from in front when the list does not have it. */
    fun episodeSource(opening: IllnessEpisodeDTO?, episodes: List<IllnessEpisodeDTO>): List<IllnessEpisodeDTO> =
        if (opening == null || episodes.any { it.id == opening.id }) episodes else listOf(opening) + episodes

    fun confirmAction(isEnabled: Boolean, perform: suspend () -> Boolean): HLSheetAction = HLSheetAction.save(isEnabled = isEnabled, perform = perform)

    /** One request for each pick, in the order of the taps, with the same time, note and link. */
    fun creates(picks: SymptomPicks, occurredAt: Instant, note: String, episodeId: String?): List<SymptomEventCreate> = picks.picked.mapNotNull { id ->
        picks.intensities[id]?.let { SymptomEventCreate(definitionId = id, occurredAt = occurredAt, intensity = it, note = note, episodeId = episodeId) }
    }

    /** After a save that stopped half way: how many went out, and why no more. */
    fun partialMessage(saved: Int, total: Int, reason: String?): String? =
        if (saved > 0) listOfNotNull(localized("symptoms.save.partly %lld %lld", saved, total), reason).joinToString(" ") else reason

    /** What the page says of a refusal. Null for one the person caused by leaving. */
    fun message(`for`: Exception): String? = when {
        SymptomEventsRepository.isEpisodeNotOpen(`for`) -> localized("symptoms.error.episodeNotOpen")
        SymptomEventsRepository.isGone(`for`) -> localized("symptoms.error.gone")
        `for` !is HLError -> localized("illness.save.failed")
        `for` is HLError.Canceled -> null
        `for` is HLError.ModuleDisabled || `for` is HLError.Server && `for`.status == 403 -> localized("symptoms.error.notAllowed")
        else -> `for`.userFacingDescription.ifEmpty { localized("illness.save.failed") }
    }
}

/** The `@State` of [SymptomEventSheet], its rules and its writes. */
class SymptomEventSheetState(
    private val mode: SymptomEventSheet.Mode,
    private val episode: IllnessEpisodeDTO?,
    private val episodes: List<IllnessEpisodeDTO>,
    private val repository: SymptomEventsRepository?,
    private val onDone: suspend () -> Unit,
) {
    val editedEvent: SymptomEvent? = (mode as? SymptomEventSheet.Mode.Edit)?.event
    private val initialDraft = editedEvent?.let {
        SymptomEventSheet.Draft(it.definitionId, it.intensity, it.occurredDate ?: HLClock.now(), it.episodeId, it.note ?: "")
    } ?: SymptomEventSheet.Draft(null, null, HLClock.now(), episode?.id, "")
    private val definitionId = initialDraft.definitionId
    var intensity: Int? by mutableStateOf(initialDraft.intensity)
    var occurredAt by mutableStateOf(initialDraft.occurredAt)
    var chosenEpisodeId: String? by mutableStateOf(initialDraft.episodeId)
    var note by mutableStateOf(initialDraft.note)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var errorText: String? by mutableStateOf(null)
        private set
    var showDiscardConfirm by mutableStateOf(false)
    private var lastIntensities: Map<String, Int> = emptyMap()

    /** What is picked, each symptom with its intensity. */
    var picks by mutableStateOf(SymptomPicks())
        private set

    private val currentDraft: SymptomEventSheet.Draft
        get() = SymptomEventSheet.Draft(definitionId, intensity, occurredAt, chosenEpisodeId, note, picks)

    val isDirty: Boolean get() = initialDraft != currentDraft

    val holdsBack: Boolean get() = SymptomEventSheet.holdsBack(initial = initialDraft, current = currentDraft, isWorking = isWorking)

    val episodeOptions: List<IllnessEpisodeDTO>
        get() = SymptomEpisodeLink.options(
            from = SymptomEventSheet.episodeSource(opening = episode, episodes = episodes), at = occurredAt, keep = editedEvent?.episodeId,
        )

    private val effectiveEpisodeId: String? get() = SymptomEpisodeLink.effective(chosen = chosenEpisodeId, options = episodeOptions)

    val canSave: Boolean
        get() {
            val complete = if (editedEvent == null) picks.isComplete else definitionId != null && intensity != null
            return !isWorking && repository != null && complete && occurredAt <= HLClock.now().plusSeconds(300)
        }

    /** The page says that several can be picked. */
    val offersSeveral: Boolean get() = (mode as? SymptomEventSheet.Mode.Create)?.let { it.definitions.size > 1 } ?: false

    fun onNote(newValue: String) {
        note = if (newValue.characterCount > SymptomEventSheet.noteLimit) newValue.prefixCharacters(SymptomEventSheet.noteLimit) else newValue
    }

    /** A pick begins with the intensity the symptom had last. */
    suspend fun loadLastIntensities() {
        if (editedEvent != null || repository == null) return
        try {
            lastIntensities = repository.latestIntensities()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.ui.debug("Symptom last intensities unavailable")
        }
    }

    fun toggle(id: String) {
        picks = picks.toggle(id, last = lastIntensities[id])
    }

    /** Of one pick, or of the row that stands there before the first one. */
    fun pickIntensity(id: String?): Int? = if (id == null) picks.draft else picks.intensities[id]

    fun setPickIntensity(id: String?, value: Int?) {
        picks = if (id == null) picks.copy(draft = value) else picks.setIntensity(id, value)
    }

    fun label(of: String): String =
        SymptomEventFormat.label((mode as? SymptomEventSheet.Mode.Create)?.definitions?.firstOrNull { it.id == of }?.label)

    fun goBack(dismiss: () -> Unit) = when (SymptomEventSheet.backStep(initial = initialDraft, current = currentDraft, isWorking = isWorking)) {
        HLSheetBar.CloseStep.locked -> Unit
        HLSheetBar.CloseStep.asksFirst -> showDiscardConfirm = true
        HLSheetBar.CloseStep.leaves -> dismiss()
    }

    /** True once the entry is kept and the list knows it. */
    suspend fun save(): Boolean {
        val repository = repository ?: return false
        isWorking = true
        errorText = null
        try {
            val event = editedEvent ?: return saveNew(repository)
            val intensity = intensity ?: return false
            val patch = SymptomEventPatch.between(event, occurredAt = occurredAt, intensity = intensity, note = note, episodeId = effectiveEpisodeId)
            if (!patch.isEmpty) repository.update(event.id, patch)
            onDone()
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            errorText = SymptomEventSheet.message(error)
            return false
        } finally {
            isWorking = false
        }
    }

    /** A refusal half way keeps what has not arrived, so nothing is noted twice. */
    private suspend fun saveNew(repository: SymptomEventsRepository): Boolean {
        val bodies = SymptomEventSheet.creates(picks, occurredAt = occurredAt, note = note, episodeId = effectiveEpisodeId)
        if (bodies.isEmpty()) return false
        val outcome = repository.createAll(bodies)
        val failure = outcome.failure
        if (failure == null) {
            onDone()
            return true
        }
        val total = picks.picked.size
        picks = picks.keepOnly(picks.picked.filter { it !in outcome.saved })
        errorText = SymptomEventSheet.partialMessage(saved = outcome.saved.size, total = total, reason = SymptomEventSheet.message(failure))
        if (outcome.saved.isNotEmpty()) onDone()
        return false
    }

    suspend fun delete(dismiss: () -> Unit) {
        val repository = repository ?: return
        val event = editedEvent ?: return
        isWorking = true
        errorText = null
        try {
            repository.delete(event.id)
            finish(dismiss)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // One that is gone already is what was wanted; the list has to change.
            if (SymptomEventsRepository.isGone(error)) finish(dismiss) else errorText = SymptomEventSheet.message(error)
        } finally {
            isWorking = false
        }
    }

    private suspend fun finish(dismiss: () -> Unit) {
        onDone()
        dismiss()
    }
}

/** A page of the stack, not a sheet: notes one or several symptoms, or changes one. With open input it is left by the cross, which asks. */
@Composable
fun SymptomEventSheet(
    mode: SymptomEventSheet.Mode,
    episode: IllnessEpisodeDTO?,
    episodes: List<IllnessEpisodeDTO>,
    repository: SymptomEventsRepository?,
    onBack: () -> Unit,
    /** The symptom that is picked when a new entry opens. */
    picked: String? = null,
    onDone: suspend () -> Unit,
) {
    // As long as the page: what was picked and typed stays while another tab is in front, and so does a save that is running.
    val state = rememberPageStore("symptoms.event") {
        SymptomEventSheetState(mode, episode, episodes, repository, onDone).also { if (picked != null) it.toggle(picked) }
    }
    // The entry may be gone after the page is. What came in its place stays then.
    val dismiss = LocalDismiss.current
    LaunchedEffect(Unit) { state.loadLastIntensities() }
    BackHandler(enabled = state.holdsBack) { state.goBack(dismiss) }
    HLNavigationPage(
        onBack,
        title = when (mode) {
            is SymptomEventSheet.Mode.Create -> localizedString("symptoms.add")
            is SymptomEventSheet.Mode.Edit -> SymptomEventFormat.label(mode.label)
        },
        close = if (state.holdsBack) {
            HLPageClose(HLControlWord.cancel.text, "symptoms.edit.back", isEnabled = !state.isWorking) { state.goBack(dismiss) }
        } else {
            null
        },
        trailing = { HlConfirmBar(SymptomEventSheet.confirmAction(isEnabled = state.canSave) { state.save() }, identifier = SymptomEventSheet.saveIdentifier) },
    ) { Form(state, mode, dismiss) }
    HlDiscardGuard(state.isDirty, state.showDiscardConfirm, { state.showDiscardConfirm = false }, isSaving = state.isWorking, onDiscard = dismiss)
}

@Composable
private fun Form(state: SymptomEventSheetState, mode: SymptomEventSheet.Mode, dismiss: () -> Unit) = HLForm {
    Section(footer = { ScaleFooter(state) }) {
        SymptomField(state, mode)
        IntensityRows(state)
    }
    Section {
        DatePicker(state.occurredAt, { state.occurredAt = it }, Modifier.testTag("symptoms.edit.when"), latest = HLClock.now()) {
            HLRowTitle(localizedString("symptoms.field.when"))
        }
        val options = state.episodeOptions
        if (options.isNotEmpty()) {
            HLFormPicker(
                localizedString("symptoms.field.episode"), state.chosenEpisodeId, { state.chosenEpisodeId = it }, listOf<String?>(null) + options.map { it.id },
                Modifier.testTag("symptoms.edit.episode"),
            ) { id -> options.firstOrNull { it.id == id }?.label ?: localizedString("symptoms.field.episodeNone") }
        }
    }
    Section(header = { HLSectionHeader(localizedString("symptoms.field.note"), rank = HLSectionRank.group) }) {
        TextField(
            localizedString("symptoms.field.notePlaceholder"), state.note, { state.onNote(it) }, Modifier.testTag("symptoms.edit.note"),
            growsVertically = true, minLines = 2, maxLines = 5,
        )
    }
    state.errorText?.let { Section { HLFormErrorText(it) } }
    if (state.editedEvent != null) {
        Section {
            HLDeleteButton(
                HLDeleteButton.Form.row, HLDeleteAction.confirmed(title = localizedString("symptoms.delete.question")) { state.delete(dismiss) },
                Modifier.testTag("symptoms.edit.delete"), title = localizedString("symptoms.delete.action"), enabled = !state.isWorking,
            )
        }
    }
}

@Composable
private fun ScaleFooter(state: SymptomEventSheetState) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    if (state.offersSeveral) Text(localizedString("symptoms.field.severalHint"), Modifier.testTag("symptoms.edit.severalHint"))
    if (state.picks.holdsPreset) Text(localizedString("symptoms.intensity.preset"), Modifier.testTag("symptoms.edit.intensityPreset"))
    Text(localizedString("symptoms.intensity.scale"))
}

/** Chips to pick from, the ones felt most lately first, or the name of the one that is changed. */
@Composable
private fun SymptomField(state: SymptomEventSheetState, mode: SymptomEventSheet.Mode) = when (mode) {
    is SymptomEventSheet.Mode.Create -> SymptomChipPicker(SymptomUsage.orderedByUse(mode.definitions), picked = state.picks.picked) { state.toggle(it) }
    is SymptomEventSheet.Mode.Edit -> LabeledContent({ HLRowTitle(localizedString("symptoms.field.symptom")) }) { Text(SymptomEventFormat.label(mode.label)) }
}

/** One row for each pick; before the second pick it is the one row that stood there from the beginning. */
@Composable
private fun IntensityRows(state: SymptomEventSheetState) {
    val picked = state.picks.picked
    when {
        state.editedEvent != null -> IntensityPicker(
            localizedString("symptoms.field.intensity"), state.intensity, { state.intensity = it }, "symptoms.edit.intensity", allowsNone = false,
        )
        picked.size < 2 -> IntensityPicker(
            localizedString("symptoms.field.intensity"), state.pickIntensity(picked.firstOrNull()), { state.setPickIntensity(picked.firstOrNull(), it) },
            "symptoms.edit.intensity", allowsNone = true,
        )
        else -> for (id in picked) {
            key(id) {
                IntensityPicker(
                    localizedString("symptoms.field.intensityFor %@", state.label(of = id)), state.pickIntensity(id), { state.setPickIntensity(id, it) },
                    "symptoms.edit.intensity.$id", allowsNone = true,
                )
            }
        }
    }
}

@Composable
private fun IntensityPicker(title: String, selection: Int?, onSelect: (Int?) -> Unit, identifier: String, allowsNone: Boolean) = HLFormPicker(
    title, selection, onSelect, (if (allowsNone) listOf<Int?>(null) else emptyList()) + SymptomEvent.intensityRange, Modifier.testTag(identifier),
) { value -> value?.let { HLNumberFormat.decimal(it.toDouble(), fractionDigits = 0) } ?: localizedString("symptoms.field.choose") }
// inlined: SymptomPickerStyle: HLFormPicker puts the value under the title at the accessibility sizes, where iOS opens a page of its own

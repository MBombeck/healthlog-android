package dev.healthlog.android.screens.seizures

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Stepper
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.seizures.SeizureCertainty
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDurationSource
import dev.healthlog.android.models.seizures.SeizureEmergency
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureInjury
import dev.healthlog.android.models.seizures.SeizureObserverRole
import dev.healthlog.android.models.seizures.SeizureOnsetPrecision
import dev.healthlog.android.models.seizures.SeizurePostictal
import dev.healthlog.android.models.seizures.SeizureSemiology
import dev.healthlog.android.models.seizures.SeizureSleepState
import dev.healthlog.android.models.seizures.SeizureTrigger
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.models.seizures.SeizureWord
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant

/** What the form edits. */
data class SeizureEventDraft(
    val typeProfileId: String?,
    val onset: Instant,
    val onsetPrecision: SeizureOnsetPrecision,
    val minutes: String,
    val seconds: String,
    val durationSource: SeizureDurationSource,
    val count: Int,
    val certainty: SeizureCertainty,
    val sleepState: SeizureSleepState,
    val semiology: List<SeizureSemiology>,
    val triggers: List<SeizureTrigger>,
    val postictal: List<SeizurePostictal>,
    val injuries: List<SeizureInjury>,
    val emergency: SeizureEmergency,
    val witnessed: Boolean?,
    val witnessRole: SeizureObserverRole?,
    val note: String,
) {
    val durationSec: Int? get() = SeizurePresentation.seconds(minutes = minutes, seconds = seconds)

    /** The two fields are empty, or say a duration of at most a day. */
    val isValid: Boolean get() = minutes.trimmingWhitespaces().isEmpty() && seconds.trimmingWhitespaces().isEmpty() || durationSec != null

    fun write(mode: SeizureEventWrite.Mode) = SeizureEventWrite(
        mode = mode,
        typeProfileId = typeProfileId,
        onsetAt = SeizureDateFormat.wire(onset),
        onsetPrecision = onsetPrecision,
        durationSec = durationSec,
        durationSource = if (durationSec == null) SeizureDurationSource.unknown else durationSource,
        count = count,
        certainty = certainty,
        sleepState = sleepState,
        semiology = semiology,
        triggers = triggers,
        postictal = postictal,
        injuries = injuries,
        emergency = emergency,
        witnessed = witnessed,
        witnessRole = witnessRole.takeIf { witnessed == true },
        note = note,
    )

    companion object {
        fun of(editing: SeizureEventDTO?, pickedTypeId: String?, now: Instant = HLClock.now()): SeizureEventDraft {
            val (minutes, seconds) = SeizurePresentation.split(editing?.durationSec)
            return SeizureEventDraft(
                typeProfileId = if (editing == null) pickedTypeId else editing.typeProfileId,
                onset = editing?.onsetDate ?: now,
                onsetPrecision = editing?.onsetPrecision ?: SeizureOnsetPrecision.approx,
                minutes = minutes,
                seconds = seconds,
                durationSource = if (editing?.durationSource == SeizureDurationSource.timed) SeizureDurationSource.timed else SeizureDurationSource.estimated,
                count = editing?.count ?: 1,
                certainty = editing?.certainty ?: SeizureCertainty.confirmed,
                sleepState = editing?.sleepState ?: SeizureSleepState.unknown,
                semiology = editing?.semiology.orEmpty(),
                triggers = editing?.triggers.orEmpty(),
                postictal = editing?.postictal.orEmpty(),
                injuries = editing?.injuries.orEmpty(),
                emergency = editing?.emergency ?: SeizureEmergency.noneNoted,
                witnessed = editing?.witnessed,
                witnessRole = editing?.witnessRole,
                note = editing?.note ?: "",
            )
        }
    }
}

/** The `@State` of [SeizureEventSheet] and its save. */
class SeizureEventSheetState(private val store: SeizuresStore, val editing: SeizureEventDTO?) {
    var draft by mutableStateOf(SeizureEventDraft.of(editing, pickedTypeId = store.pickedTypeId))
    val baseline = draft

    /** One for this seizure, also when it is sent a second time. */
    private val attempt = CreateAttempt<SeizureEventWrite>()

    /** Filed by an earlier try, with less than the form says now: from then on saving changes it. */
    private var filedId: String? = null
    var saveError: String? by mutableStateOf(null)
        private set

    /** The active types, and the one of this seizure even when it is archived. */
    val typeChoices: List<SeizureTypeDTO>
        get() {
            val types = store.types
            val own = editing?.typeProfileId?.takeIf { id -> types.none { it.id == id } }
            return types + listOfNotNull(store.diary?.type(id = own))
        }

    /** True when the sheet may close. */
    suspend fun save(): Boolean {
        saveError = null
        val existing = editing?.id ?: filedId
        val saved = if (existing != null) store.update(existing, draft.write(mode = SeizureEventWrite.Mode.update)) else file()
        if (saved == null) saveError = store.lastError ?: localized("seizures.saveError")
        return saved != null
    }

    private suspend fun file(): SeizureEventDTO? {
        val body = draft.write(mode = SeizureEventWrite.Mode.create)
        val created = store.create(body, attempt = attempt) ?: return null
        if (attempt.filed == body) return created
        filedId = created.id
        return store.update(created.id, draft.write(mode = SeizureEventWrite.Mode.update))
    }
}

/** Notes a seizure nobody timed, or adds the details to one. */
@Composable
fun SeizureEventSheet(store: SeizuresStore, editing: SeizureEventDTO?, state: SeizureEventSheetState = remember { SeizureEventSheetState(store, editing) }) = with(state) {
    HLSheetScaffold(
        localizedString(if (editing == null) "seizures.sheet.newTitle" else "seizures.sheet.editTitle"),
        action = if (editing == null) HLSheetAction.add(isEnabled = draft.isValid) { save() } else HLSheetAction.save(isEnabled = draft.isValid) { save() },
        isDirty = draft != baseline,
    ) {
        HLForm {
            WhenSection()
            DurationSection(
                localizedString("seizures.sheet.duration"), localizedString("seizures.sheet.durationHint"), draft.minutes, draft.seconds,
                { draft = draft.copy(minutes = it) }, { draft = draft.copy(seconds = it) },
            ) {
                if (draft.durationSec != null) {
                    WordPicker(
                        localizedString("seizures.sheet.durationSource"), draft.durationSource, { draft = draft.copy(durationSource = it) },
                        listOf(SeizureDurationSource.timed, SeizureDurationSource.estimated),
                    )
                }
            }
            KindSection()
            ChipSection(localizedString("seizures.sheet.semiology"), SeizureSemiology.choices, draft.semiology, { draft = draft.copy(semiology = it) })
            AfterSection()
            ContextSection()
            Section(header = { HLSectionHeader(localizedString("seizures.sheet.note")) }) {
                TextField(
                    localizedString("seizures.sheet.note"), draft.note, { draft = draft.copy(note = it) }, Modifier.testTag("seizures.sheet.note"),
                    growsVertically = true, minLines = 2, maxLines = 5,
                )
            }
            saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

@Composable
private fun SeizureEventSheetState.WhenSection() = Section(
    footer = if (editing == null) { { Text(localizedString("seizures.sheet.description")) } } else null,
) {
    val types = typeChoices
    HLFormPicker(
        localizedString("seizures.sheet.type"), draft.typeProfileId, { draft = draft.copy(typeProfileId = it) }, listOf<String?>(null) + types.map { it.id },
        Modifier.testTag("seizures.sheet.type"),
    ) { id -> types.firstOrNull { it.id == id }?.displayName ?: localizedString("seizures.untyped") }
    DatePicker(draft.onset, { draft = draft.copy(onset = it) }, latest = HLClock.now().addingTimeInterval(300.0), stored = editing?.onsetDate) { HLRowTitle(localizedString("seizures.sheet.onset")) }
    WordPicker(localizedString("seizures.sheet.onsetPrecision"), draft.onsetPrecision, { draft = draft.copy(onsetPrecision = it) }, SeizureOnsetPrecision.choices)
}

/** Minutes and seconds beside each other. The type of a seizure has the same two fields. */
@Composable
internal fun DurationSection(
    title: String,
    hint: String,
    minutes: String,
    seconds: String,
    onMinutes: (String) -> Unit,
    onSeconds: (String) -> Unit,
    more: @Composable () -> Unit = {},
) = Section(header = { HLSectionHeader(title) }, footer = { Text(hint) }) {
    val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
        TextField(localizedString("seizures.sheet.minutes"), minutes, onMinutes, Modifier.weight(1f).testTag("seizures.sheet.minutes"), keyboardOptions = digits)
        Text(":", HLTextRole.rowSubtitle, Modifier.clearAndSetSemantics {})
        TextField(localizedString("seizures.sheet.seconds"), seconds, onSeconds, Modifier.weight(1f).testTag("seizures.sheet.seconds"), keyboardOptions = digits)
    }
    more()
}

@Composable
private fun SeizureEventSheetState.KindSection() = Section(footer = { Text(localizedString("seizures.sheet.countHint")) }) {
    WordPicker(localizedString("seizures.sheet.certainty"), draft.certainty, { draft = draft.copy(certainty = it) }, SeizureCertainty.choices)
    CountStepper(localizedString("seizures.sheet.count"), draft.count, SeizureEventWrite.countRange, { draft = draft.copy(count = it) })
    WordPicker(localizedString("seizures.sheet.sleepState"), draft.sleepState, { draft = draft.copy(sleepState = it) }, SeizureSleepState.choices)
}

@Composable
private fun SeizureEventSheetState.AfterSection() {
    ChipSection(localizedString("seizures.sheet.postictal"), SeizurePostictal.choices, draft.postictal, { draft = draft.copy(postictal = it) })
    ChipSection(localizedString("seizures.sheet.injuries"), SeizureInjury.choices, draft.injuries, { draft = draft.copy(injuries = it) })
    Section { WordPicker(localizedString("seizures.sheet.emergency"), draft.emergency, { draft = draft.copy(emergency = it) }, SeizureEmergency.choices) }
}

@Composable
private fun SeizureEventSheetState.ContextSection() {
    ChipSection(
        localizedString("seizures.sheet.triggers"), SeizureTrigger.choices, draft.triggers, { draft = draft.copy(triggers = it) }, footer = localizedString("seizures.sheet.triggersHint"),
    )
    Section {
        HLFormPicker(localizedString("seizures.sheet.witnessed"), draft.witnessed, { draft = draft.copy(witnessed = it) }, listOf(null, true, false)) {
            localizedString(
                when (it) {
                    null -> "seizures.notRecorded"
                    true -> "seizures.answer.yes"
                    false -> "seizures.answer.no"
                },
            )
        }
        if (draft.witnessed == true) {
            WordOrNonePicker(localizedString("seizures.sheet.witnessRole"), draft.witnessRole, { draft = draft.copy(witnessRole = it) }, SeizureObserverRole.choices)
        }
    }
}

/** One word of a vocabulary. */
@Composable
internal fun <Value : SeizureWord> WordPicker(title: String, selection: Value, onSelect: (Value) -> Unit, choices: List<Value>, modifier: Modifier = Modifier) =
    HLFormPicker(title, selection, onSelect, choices, modifier) { it.label }

/** One word of a vocabulary, or that nothing was noted. */
@Composable
internal fun <Value : SeizureWord> WordOrNonePicker(title: String, selection: Value?, onSelect: (Value?) -> Unit, choices: List<Value>, modifier: Modifier = Modifier) =
    HLFormPicker(title, selection, onSelect, listOf<Value?>(null) + choices, modifier) { it?.label ?: localizedString("seizures.notRecorded") }

/** A number with its name, and minus and plus. */
@Composable
internal fun CountStepper(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier) = Stepper(value, range, onChange, modifier) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        HLRowTitle(title, Modifier.weight(1f))
        Text(HLNumberFormat.decimal(value.toDouble(), fractionDigits = 0), HLTextRole.rowValue)
    }
}

@Composable
private fun <Value : SeizureWord> ChipSection(title: String, values: List<Value>, selection: List<Value>, onChange: (List<Value>) -> Unit, footer: String? = null) =
    Section(header = { HLSectionHeader(title) }, footer = footer?.let { { Text(it) } }) { SeizureChoiceChips(values, selection, onChange) }

/** Any number of words, in the order they were picked. */
@Composable
fun <Value : SeizureWord> SeizureChoiceChips(values: List<Value>, selection: List<Value>, onChange: (List<Value>) -> Unit) = HLFlowLayout {
    for (value in values) {
        key(value) {
            val isOn = value in selection
            HLChip(value.label, isSelected = isOn) { onChange(if (isOn) selection - value else selection + value) }
        }
    }
}

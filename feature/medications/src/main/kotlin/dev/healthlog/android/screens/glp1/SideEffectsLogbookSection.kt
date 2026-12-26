package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLMenuLabel
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Menu
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Slider
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.SideEffectTaxonomy
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.screens.shared.FormSaveGate
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.limited
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

object SideEffectsLogbookSection {
    fun dayLabel(day: Instant): String {
        val calendar = Calendar(HLClock.zone())
        return when {
            calendar.isDate(day, inSameDayAs = HLClock.now()) -> localized("Today")
            calendar.day(day) == calendar.day(HLClock.now()).minusDays(1) -> localized("Yesterday")
            else -> HLDateFormat.date(day)
        }
    }

    /** The name of an entry: the server's own, else the app's, else what the server offers under it. */
    fun label(entry: SideEffectEntrySnapshot, taxonomy: SideEffectTaxonomy?): String =
        entry.entryLabel?.ifEmpty { null } ?: entry.kind?.let(::kindLabel) ?: taxonomy?.entry(entry.kindRaw)?.label
            ?: kindLabel(SideEffectKind.from(serverEntry = entry.kindRaw))

    fun kindLabel(kind: SideEffectKind): String =
        if (kind == SideEffectKind.unknown) localized("glp1.sideEffect.kind.unknown") else localized("glp1.sideEffect.entry.${kind.name}")

    fun categoryLabel(category: SideEffectKind.Category): String = localized(
        when (category) {
            SideEffectKind.Category.gastrointestinal -> "glp1.sideEffect.category.gi"
            SideEffectKind.Category.metabolic -> "glp1.sideEffect.category.metabolic"
            SideEffectKind.Category.injectionSite -> "glp1.sideEffect.category.injectionSite"
            SideEffectKind.Category.cognitive -> "glp1.sideEffect.category.cognitive"
            SideEffectKind.Category.glp1Specific -> "glp1.sideEffect.category.glp1Specific"
        },
    )

    /** By the mean: one severe entry colours its chip, three mild ones do not. */
    fun severityTone(weight: Int, count: Int): HLBadge.Tone = when {
        count <= 0 || weight < 3 * count -> HLBadge.Tone.neutral
        weight >= 4 * count -> HLBadge.Tone.critical
        else -> HLBadge.Tone.warning
    }

    fun severityStatus(severity: Int): HLRowStatus? {
        val tone = when (severity) {
            4, 5 -> HLBadge.Tone.critical
            3 -> HLBadge.Tone.warning
            1, 2 -> HLBadge.Tone.info
            else -> return null
        }
        return HLRowStatus(severityLabel(severity), tone = tone)
    }

    fun severityLabel(severity: Int): String = SideEffectSeverityBridge.labelKey(severity)?.let { localized("glp1.sideEffect.severity.$it") } ?: localized("—")
}

/** The logbook of side effects: how often each was noted, the row that adds one, and the entries by day. */
@Composable
fun SideEffectsLogbookSection(store: SideEffectsLogbookStore, onAdd: () -> Unit) = HlDeleteConfirmation {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
        HLSectionHeader(localizedString("Side effects"), rank = HLSectionRank.area)
        HlContainerGap(HLSpace.md) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                if (store.summaryByKind.isNotEmpty()) SummaryChips(store.summaryByKind)
                HLCard(layout = HLCardLayout.rows) {
                    HLSettingsActionRow(localizedString("Log side effect"), HLSettingsActionRow.Presents.create, Modifier.testTag("glp1.sideEffect.add"), action = onAdd)
                }
                val title = localizedString("Delete entry?")
                val message = localizedString("The history entry will be removed. This action cannot be undone.")
                for (group in store.entriesByDay) key(group.day) {
                    HLSectionHeader(SideEffectsLogbookSection.dayLabel(group.day))
                    HLCard(layout = HLCardLayout.rows) {
                        for (row in group.rows) key(row.id) {
                            Glp1RowActions(delete = HLDeleteAction.confirmed(title, message) { store.delete(row.id) }) { LogRow(row, store.taxonomy) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryChips(rows: List<SideEffectsLogbookStore.SummaryRow>) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = HLSpace.hair), Arrangement.spacedBy(HLSpace.sm)) {
        for (row in rows) {
            HLBadge(
                localizedString("%@ · %dx", SideEffectsLogbookSection.kindLabel(row.kind), row.count),
                tone = SideEffectsLogbookSection.severityTone(row.weight, row.count),
            )
        }
    }

@Composable
private fun LogRow(row: SideEffectEntrySnapshot, taxonomy: SideEffectTaxonomy?) = HLRow(
    SideEffectsLogbookSection.label(row, taxonomy),
    detail = HLRowDetail.text(
        HLTimeFormat.time(row.loggedAt, UserDefaults.standard),
        row.note?.replace('\n', ' ') ?: if (row.noteUnreadable) localizedString("glp1.sideEffect.note.unreadable") else null,
    ),
    status = SideEffectsLogbookSection.severityStatus(row.likertSeverity),
)

/** The `@State` of the sheet. */
private class SideEffectLogState(private val choices: SideEffectChoices) {
    private val openedAt = HLClock.now()
    var loggedAt: Instant by mutableStateOf(openedAt)
    var entry by mutableStateOf(choices.first)
    var severity by mutableIntStateOf(1)
    var note by mutableStateOf("")
    val gate = FormSaveGate()

    val cleanedNote: String
        get() = note.trimmingWhitespacesAndNewlines()
    val canSave: Boolean
        get() = choices.canSave(entry, cleanedNote)
    val isDirty: Boolean
        get() = loggedAt.epochSecond / 60 != openedAt.epochSecond / 60 || entry != choices.first || severity != 1 || note.isNotEmpty()
}

/** One side effect: when, what, how strong, and a note. */
@Composable
fun SideEffectLogSheet(choices: SideEffectChoices, onSave: suspend (Instant, String, Int, String?) -> HLError?) {
    val state = remember { SideEffectLogState(choices) }
    HLSheetScaffold(
        localizedString("glp1.sideEffect.sheet.title"),
        action = HLSheetAction.add(isEnabled = state.canSave) {
            state.gate.submit { onSave(state.loggedAt, state.entry, state.severity, state.cleanedNote.ifEmpty { null }) }
        },
        isDirty = state.isDirty,
        confirmIdentifier = "glp1.sheet.save",
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("When")) }) {
                DatePicker(state.loggedAt, { state.loggedAt = it }, displayedComponents = setOf(DatePickerComponent.date, DatePickerComponent.hourAndMinute)) {
                    HLRowTitle(localizedString("Date"))
                }
            }
            Section(header = { HLSectionHeader(localizedString("What")) }) { EntryPicker(choices, state.entry) { state.entry = it } }
            Section(header = { HLSectionHeader(localizedString("Severity")) }) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
                    val spoken = SideEffectsLogbookSection.severityLabel(state.severity)
                    Slider(state.severity, 1..5, { state.severity = it }, localizedString("Severity"), spoken, Modifier.testTag("glp1.sideEffect.severity"))
                    Text(spoken, HLTextRole.rowSubtitle)
                }
            }
            Section(header = { HLSectionHeader(localizedString("Note")) }) {
                TextField(
                    localizedString(if (choices.needsNote(state.entry)) "glp1.sideEffect.note.required" else "Optional"),
                    state.note, { state.note = it.limited(toUTF16 = choices.noteLimit) }, Modifier.fillMaxWidth().testTag("glp1.sideEffect.note"), growsVertically = true, minLines = 3, maxLines = 6,
                )
            }
            state.gate.error?.let { Section { HLFormErrorText(it.userFacingDescription) } }
        }
    }
}

/** `Picker` with a heading over each group. */
@Composable
private fun EntryPicker(choices: SideEffectChoices, selection: String, onSelect: (String) -> Unit) {
    val title = localizedString("Type")
    val value = choices.entry(selection)?.label.orEmpty()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        HLRowTitle(title)
        Box(Modifier.weight(1f, fill = false).padding(start = HLSpace.lg)) {
            Menu(
                content = {
                    for (group in choices.groups) {
                        Section(group.label) {
                            for (choice in group.entries) Button(choice.label, isSelected = choice.entry == selection) { onSelect(choice.entry) }
                        }
                    }
                },
                modifier = Modifier.testTag("glp1.sideEffect.entry").semantics {
                    contentDescription = title
                    stateDescription = value
                },
            ) { HLMenuLabel(value) }
        }
    }
}

// inlined: kindLabelKeys: the key of an entry ends in its name, SideEffectsLogbookSection.kindLabel
// inlined: showsAddRowOnly: GLP1DetailStack lays the rows of the empty journals out itself

package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.MoodImage
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.stores.MoodStore
import dev.healthlog.android.stores.MoodTagCatalogStore
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant

internal object EditMoodSheet {
    /** An emptied note is removed, not left to come back. */
    fun clearsNote(edited: String, stored: String?): Boolean = edited.isEmpty() && !stored.isNullOrEmpty()
}

/** The `@State` of the form, filled from the entry. */
private class EditMoodSheetState(val entry: MoodEntry, val store: MoodStore, val catalog: MoodTagCatalogStore) {
    /** An entry with a level this app does not know starts in the middle. */
    var score by mutableIntStateOf(entry.score ?: 3)
    var recordedAt: Instant by mutableStateOf(entry.recordedAt)
    var note by mutableStateOf(entry.note.orEmpty())
    var acceptedTags: List<String> by mutableStateOf(entry.tags.filter { !it.startsWith("note:") })
    var ratings: Map<String, Int> by mutableStateOf(entry.ratedFactors.firstRatings())
    var tagKeys: Set<String> by mutableStateOf(entry.tagKeys.toSet())
    var error: HLError? by mutableStateOf(null)

    /** Saved, but the server left out some of the tags. */
    var showDroppedKeys by mutableStateOf(false)

    val ratedFactors: List<MoodTagDTO> get() = catalog.catalog.categories.flatMap { it.tags.filter(MoodTagCatalog::isVisibleRated) }

    private val formFingerprint: List<Any> get() = listOf(score, recordedAt, note, acceptedTags, ratings, tagKeys)
    private val baseline = formFingerprint
    val isDirty: Boolean get() = baseline != formFingerprint

    /** True closes the sheet. When the server left something out, it says so first. */
    suspend fun save(): Boolean {
        error = null
        val ok = store.update(
            entry,
            score = score,
            tags = acceptedTags,
            tagKeys = catalog.catalog.orderedKeys(from = tagKeys),
            ratedFactors = ratedFactors.payload(ratings),
            recordedAt = recordedAt,
            note = note.ifEmpty { null },
            clearsNote = EditMoodSheet.clearsNote(edited = note, stored = entry.note),
        )
        if (!ok) error = store.error ?: HLError.Unknown(localized("Could not save"))
        showDroppedKeys = ok && store.lastWriteDroppedKeys.isNotEmpty()
        return ok && !showDroppedKeys
    }
}

/** Everything about one entry. The caller puts it into a [Sheet][dev.healthlog.android.designsystem.Sheet]. */
@Composable
fun EditMoodSheet(entry: MoodEntry, store: MoodStore, catalog: MoodTagCatalogStore, onDismiss: () -> Unit) {
    val state = remember(entry.id) { EditMoodSheetState(entry, store, catalog) }
    HLSheetScaffold(
        localizedString("Edit"),
        action = HLSheetAction.save { state.save().also { if (it) onDismiss() } },
        isDirty = state.isDirty,
    ) { state.Content() }
    HlAcknowledgeAlert(
        localizedString("mood.droppedKeys.title"),
        state.showDroppedKeys,
        onDismiss = {
            state.showDroppedKeys = false
            onDismiss()
        },
        message = localizedString("mood.droppedKeys.message"),
    )
}

@Composable
private fun EditMoodSheetState.Content() = HLForm {
    Section(header = { HLSectionHeader(localizedString("Mood")) }) { MoodPickerRow() }
    val factors = ratedFactors
    if (factors.isNotEmpty()) {
        Section(header = { HLSectionHeader(localizedString("mood.ratedFactors.title")) }) {
            Column(Modifier.fillMaxWidth().padding(vertical = HLSpace.xxs), Arrangement.spacedBy(HLLayout.cardGap)) {
                for (factor in factors) key(factor.key) { MoodRatedFactorRow(factor, ratings[factor.key], { ratings = ratings + (factor.key to it) }) }
            }
        }
    }
    Section(header = { HLSectionHeader(localizedString("Tags")) }) {
        MoodTagPicker(catalog, tagKeys, { tagKeys = it }, Modifier.padding(vertical = HLSpace.xxs))
    }
    Section(header = { HLSectionHeader(localizedString("Time")) }) {
        DatePicker(recordedAt, { recordedAt = it }, stored = entry.recordedAt) { HLRowTitle(localizedString("Recorded at")) }
    }
    Section(header = { HLSectionHeader(localizedString("Note")) }) {
        TextField(
            localizedString("Optional"), note, { note = it },
            growsVertically = true, minLines = 2, maxLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        MoodFreeTextTagInput(acceptedTags, { acceptedTags = it })
    }
    error?.let { Section { HLFormErrorText(it.userFacingDescription) } }
}

/** Five faces beside each other, from the accessibility sizes on under each other with their words beside them. */
@Composable
private fun EditMoodSheetState.MoodPickerRow() {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(Modifier.fillMaxWidth().padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.xs)) { for (value in 1..5) MoodPickerButton(value, stacked = true) }
    } else {
        Row(Modifier.fillMaxWidth().padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.sm)) {
            for (value in 1..5) MoodPickerButton(value, stacked = false, Modifier.weight(1f))
        }
    }
}

@Composable
private fun EditMoodSheetState.MoodPickerButton(value: Int, stacked: Boolean, modifier: Modifier = Modifier) {
    val isChosen = score == value
    val spokenValue = localizedString("%lld of 5", value)
    Button(
        { score = value },
        modifier.semantics {
            contentDescription = MoodCopy.accessibilityLabel(value)
            stateDescription = spokenValue
            selected = isChosen
        },
        style = HLPressableButtonStyle.hlRow,
    ) {
        val face = @Composable {
            Box(Modifier.size(48.dp).then(if (isChosen) Modifier.strokeBorder(HLAccent.userBrandTint, 2.dp, Circle) else Modifier), Alignment.Center) {
                MoodImage(value, Modifier.size(40.dp).scale(if (isChosen) 1.05f else 1f))
            }
        }
        val word = @Composable {
            Text(
                MoodCopy.scoreLabel(value), Modifier.clearAndSetSemantics {}, Font.hlCaption, if (isChosen) HLAccent.userBrandTint else HLText.secondary,
                lineLimit = if (stacked) null else 2, multilineTextAlignment = if (stacked) TextAlign.Start else TextAlign.Center,
            )
        }
        if (stacked) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) { face(); word() }
        } else {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterHorizontally) { face(); word() }
        }
    }
}

// inlined: prefill, ratedFactorsPayload, catalogOrderedSelection: the state is made from the entry, the rest is in `save`
// omitted: haptic, suggestions, isSuggesting, suggestionError, acceptPulse, suggestTagsButton, suggestionsPanel, suggestionFallbackRow, suggestionFallbackMessage, runSuggest, accept: suggestions of the model on the device, which Android has no counterpart for
// omitted: HLSpace.sm 1 of 2: around the button that suggests tags; no model answers on the phone itself

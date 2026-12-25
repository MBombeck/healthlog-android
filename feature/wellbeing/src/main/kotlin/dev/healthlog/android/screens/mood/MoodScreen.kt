package dev.healthlog.android.screens.mood

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.GraphicalDatePicker
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLConfirmGlyph
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLMotion
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.MoodImage
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.PresentationDetent
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.designsystem.weekdayDayMonth
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.models.RatedFactorInput
import dev.healthlog.android.models.RatedFactorOutput
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.stores.MoodStore
import dev.healthlog.android.stores.MoodTagCatalogStore
import dev.healthlog.android.stores.MoodTagManagementStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/** The `@State` of the page. */
internal class MoodScreenState(val store: MoodStore, val catalog: MoodTagCatalogStore) {
    var selectedDate: Instant by mutableStateOf(HLClock.now())
    var showDatePicker by mutableStateOf(false)
    var lastTappedScore: Int? by mutableStateOf(null)

    /** The save arrived. */
    var tapCount by mutableIntStateOf(0)

    /** The finger touched a face; felt before the network answers. */
    var tapImpactCount by mutableIntStateOf(0)

    /** Saved, but the server left out some of the tags. */
    var showDroppedKeys by mutableStateOf(false)

    var annotatingEntry: MoodEntry? by mutableStateOf(null)
    var annotateNote by mutableStateOf("")
    var annotateTags: List<String> by mutableStateOf(emptyList())
    var annotateTagKeys: Set<String> by mutableStateOf(emptySet())
    var annotateRatings: Map<String, Int> by mutableStateOf(emptyMap())

    val ratedFactors: List<MoodTagDTO> get() = catalog.catalog.categories.flatMap { it.tags.filter(MoodTagCatalog::isVisibleRated) }

    /** The panel as it opened. What differs from it is lost with the sheet. */
    private var baseline: List<Any>? by mutableStateOf(null)
    private val panel: List<Any> get() = listOf(annotateNote, annotateTags, annotateTagKeys, annotateRatings)

    /** iOS 1.7 closes over a note and tags that were never sent. */
    val isDirty: Boolean get() = baseline.let { it != null && it != panel }
    private var isSaving = false

    /** The moment the open entry was logged or moved to. */
    private var annotatedDate: Instant? = null

    /** One request at a time: two taps in a row are one entry and its correction. */
    private suspend fun saving(write: suspend () -> Unit) {
        if (isSaving) return
        isSaving = true
        try {
            write()
        } finally {
            isSaving = false
        }
    }

    suspend fun record(score: Int) = saving {
        tapImpactCount += 1
        val open = annotatingEntry
        if (open == null) log(score) else correct(open, score)
    }

    /**
     * Another face for the entry that is open. iOS 1.7 logs a second one, which
     * the server refuses with 409: the first face stays, and nobody is told.
     */
    private suspend fun correct(open: MoodEntry, score: Int) {
        if (open.score == score && annotatedDate == selectedDate) return
        val before = lastTappedScore
        lastTappedScore = score
        val saved = store.update(open, score = score, tags = open.tags, recordedAt = selectedDate, note = open.note)
        if (!saved) {
            lastTappedScore = before
            return
        }
        annotatedDate = selectedDate
        annotatingEntry = store.entries.firstOrNull { it.id == open.id } ?: open.copy(mood = ServerMoodLevel.of(score = score), moodLoggedAt = selectedDate)
        tapCount += 1
    }

    private suspend fun log(score: Int) {
        lastTappedScore = score
        val saved = store.logUndoable(score = score, recordedAt = selectedDate) ?: return
        tapCount += 1
        annotatedDate = selectedDate
        // The sheet stays and offers what else there is to say.
        annotatingEntry = saved
        annotateNote = saved.note.orEmpty()
        annotateTags = emptyList()
        annotateTagKeys = saved.tagKeys.toSet()
        annotateRatings = saved.ratedFactors.firstRatings()
        baseline = panel
    }

    /** What was added goes onto the entry that was just logged, then the sheet closes. */
    suspend fun commitAnnotation(dismiss: () -> Unit) = saving {
        val entry = annotatingEntry ?: return@saving dismiss()
        val note = annotateNote.trimmingWhitespacesAndNewlines()
        val tagKeys = catalog.catalog.orderedKeys(from = annotateTagKeys)
        val factors = ratedFactors.payload(annotateRatings)
        if (note.isNotEmpty() || annotateTags.isNotEmpty() || tagKeys.isNotEmpty() || factors.isNotEmpty()) {
            val saved = store.update(
                entry,
                score = entry.score,
                tags = annotateTags,
                tagKeys = tagKeys,
                ratedFactors = factors,
                recordedAt = entry.recordedAt,
                note = note.ifEmpty { null },
            )
            // Refused: the banner says why, and what was typed stays.
            if (!saved) return@saving
        }
        baseline = null
        annotatingEntry = null
        if (store.lastWriteDroppedKeys.isEmpty()) dismiss() else showDroppedKeys = true
    }
}

/** A key the server sent twice keeps its first rating. */
internal fun List<RatedFactorOutput>.firstRatings(): Map<String, Int> = asReversed().associate { it.key to it.rating }

/** Only what was touched, within the scale of each factor. */
internal fun List<MoodTagDTO>.payload(ratings: Map<String, Int>): List<RatedFactorInput> = mapNotNull { factor ->
    ratings[factor.key]?.let { RatedFactorInput(key = factor.key, rating = it.coerceIn(factor.scaleMin, factor.scaleMax)) }
}

/**
 * The mood in one tap: five faces, logged at once and to be undone. Then the
 * sheet grows and asks what belongs to it: factors, tags, a note.
 */
@Composable
fun MoodScreen(store: MoodStore, catalog: MoodTagCatalogStore, management: MoodTagManagementStore) {
    val state = remember { MoodScreenState(store, catalog) }
    val dismiss = LocalDismiss.current
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(Unit) { store.revalidateIfStale() }
    OnChange(state.tapImpactCount) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    OnChange(state.tapCount) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }

    HLSheetScaffold(
        localizedString("How are you?"),
        size = HLSheetSize.Standard,
        // It grows for the first entry and does not shrink again by itself.
        detent = if (state.annotatingEntry == null) PresentationDetent.Medium else PresentationDetent.Large,
        isDirty = state.isDirty,
    ) {
        // iOS 1.8.0 says "Offline" in red here and not that the entry is kept.
        HlErrorBannerOverlay(store.error.takeUnless { store.isEntryWaiting }, retry = { Task { store.load() } }) {
            HLPage {
                if (store.isEntryWaiting) Text(localizedString("medication.quick_mark.queued"), HLTextRole.prose, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                state.PickerHero(management, dismiss)
            }
        }
    }

    Sheet(state.showDatePicker, onDismiss = { state.showDatePicker = false }) { state.DatePickerSheet() }
    HlAcknowledgeAlert(
        localizedString("mood.droppedKeys.title"),
        state.showDroppedKeys,
        onDismiss = {
            state.showDroppedKeys = false
            dismiss()
        },
        message = localizedString("mood.droppedKeys.message"),
    )
}

/** "Donnerstag, 12. Nov., 08:05" */
private fun dateHeader(date: Instant): String = "${HLDateFormat.weekdayDayMonth(date)}, ${HLTimeFormat.time(date, UserDefaults.standard)}"

@Composable
private fun MoodScreenState.PickerHero(management: MoodTagManagementStore, dismiss: () -> Unit) {
    val shownDate = dateHeader(selectedDate)
    val pickDate = localizedString("Pick date")
    HLLinkButton(
        shownDate,
        Modifier.fillMaxWidth().semantics {
            contentDescription = pickDate
            stateDescription = shownDate
        },
        systemImage = "calendar",
    ) { showDatePicker = true }
    IconRow()
    AnimatedVisibility(
        annotatingEntry != null,
        enter = slideInVertically(hlAnimation(HLMotion.spring())) { it } + fadeIn(hlAnimation(HLMotion.spring())),
        exit = slideOutVertically(hlAnimation(HLMotion.spring())) { it } + fadeOut(hlAnimation(HLMotion.spring())),
    ) { HLCard(modifier = Modifier.padding(top = HLSpace.md)) { AnnotatePanel(management, dismiss) } }
}

// MARK: - The faces

@Composable
private fun MoodScreenState.IconRow() {
    // The best stands first. At the accessibility sizes one under the other, each with its word beside it.
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(Modifier.fillMaxWidth().padding(top = HLSpace.sm), Arrangement.spacedBy(HLSpace.sm)) { for (value in 5 downTo 1) MoodIconButton(value, stacked = true) }
    } else {
        Row(Modifier.fillMaxWidth().padding(top = HLSpace.sm), Arrangement.spacedBy(HLSpace.md)) {
            for (value in 5 downTo 1) MoodIconButton(value, stacked = false, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MoodScreenState.MoodIconButton(value: Int, stacked: Boolean, modifier: Modifier = Modifier) {
    val spokenValue = localizedString("%lld of 5", value)
    Button(
        { Task { record(score = value) } },
        modifier.testTag("mood.face.$value").semantics {
            contentDescription = MoodCopy.accessibilityLabel(value)
            stateDescription = spokenValue
        },
        style = HLPressableButtonStyle.hlRow,
    ) {
        val face = @Composable { Face(value) }
        val word = @Composable {
            Text(
                MoodCopy.scoreLabel(value), HLTextRole.rowSubtitle, Modifier.clearAndSetSemantics {},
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

/** The face that was saved carries the check. */
@Composable
private fun MoodScreenState.Face(value: Int) {
    val scale by animateFloatAsState(if (lastTappedScore == value) 1.08f else 1f, hlAnimation(swiftUISpring(response = 0.3, dampingFraction = 0.6)), label = "face")
    val confirmed = confirmsFace(value, savedScore = annotatingEntry?.score)
    Box(Modifier.size(56.dp)) {
        MoodImage(
            value,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        )
        Box(Modifier.align(Alignment.BottomEnd).offset(HLSpace.xs, HLSpace.xs), Alignment.Center) {
            if (confirmed) Box(Modifier.matchParentSize().padding(HLSpace.xxs).background(HLSurface.primary, Circle))
            HLConfirmGlyph(confirmed, font = Font.hlIcon(HLIconSize.lg), foregroundStyle = HLColor.statusOK)
        }
    }
}

internal fun confirmsFace(value: Int, savedScore: Int?): Boolean = savedScore == value

// MARK: - What else there is to say

@Composable
private fun MoodScreenState.AnnotatePanel(management: MoodTagManagementStore, dismiss: () -> Unit) {
    val stack = LocalHlSheetStack.current
    val manageTitle = localizedString("mood.tags.manage.title")
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        RatedFactorsSection()
        MoodTagPicker(catalog, annotateTagKeys, { annotateTagKeys = it })
        HLLinkButton(
            localizedString("mood.tags.manage.entry"), Modifier.testTag("mood.annotate.manageTags"),
            systemImage = "slider.horizontal.3", alignment = HLLinkButton.Alignment.leading,
        ) { stack?.push(manageTitle) { MoodTagManagementScreen(management) } }
        TextField(
            localizedString("mood.annotate.note.placeholder"), annotateNote, { annotateNote = it },
            Modifier.hlFieldPlate().testTag("mood.annotate.note"),
            growsVertically = true, maxLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        MoodFreeTextTagInput(annotateTags, { annotateTags = it })
        HLButton(localizedString("mood.annotate.done"), Modifier.testTag("mood.annotate.done"), variant = HLButton.Variant.secondary) {
            Task { commitAnnotation(dismiss) }
        }
    }
}

@Composable
private fun MoodScreenState.RatedFactorsSection() {
    val factors = ratedFactors
    if (factors.isEmpty()) return
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
            Image("slider.horizontal.3", Modifier.clearAndSetSemantics {}, Font.hlFootnote.weight(Font.Weight.semibold), HLText.tertiary)
            HLCardLabel(localizedString("mood.ratedFactors.title"))
        }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
            for (factor in factors) key(factor.key) { MoodRatedFactorRow(factor, annotateRatings[factor.key], { annotateRatings = annotateRatings + (factor.key to it) }) }
        }
    }
}

// MARK: - The day, up to two weeks back

private const val backdateDays = 14

@Composable
private fun MoodScreenState.DatePickerSheet() = HLSheetScaffold(localizedString("Backdate entry"), size = HLSheetSize.Standard, action = HLSheetAction.done()) {
    HLPage {
        val now = HLClock.now()
        GraphicalDatePicker(selectedDate, { selectedDate = it }, earliest = Calendar.current.dateByAddingDays(-backdateDays, to = now), latest = now)
        HLLinkButton(localizedString("Today"), Modifier.fillMaxWidth(), systemImage = "calendar") { selectedDate = HLClock.now() }
    }
}

// inlined: hlSheetHead, hlSheetPresentation: HLSheetScaffold
// omitted: t_date_time_2459: a calendar that stands open shows no label, on iOS neither
// inlined: noteRow, annotatePanelContent, annotatePanel: one panel
// omitted: HLChip, HLIconButton, mood_annotate_suggest, mood_annotate_suggest_hint, annotateSuggestions, isSuggesting, runAnnotateSuggest, acceptSuggestion, supportsTagSuggestions: suggestions of the model on the device, which Android has no counterpart for
// omitted: annotateNoteFocused: nothing puts the focus into the note on iOS either
// inlined: annotateDetent, sheetDetent, allowedDateRange: in the scaffold and in the picker
// inlined: HLLayout.cardGap 1 of 2: the page around the faces has this gap
// inlined: HLSpace.md 5 of 6, HLRadius.sm 0 of 1: hlFieldPlate is the plate under the note

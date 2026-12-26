package dev.healthlog.android.screens.timeline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.models.LifeEvent
import dev.healthlog.android.models.LifeEventCategory
import dev.healthlog.android.models.LifeEventDraft
import dev.healthlog.android.models.LifeEventPrecision
import dev.healthlog.android.models.LifeEventWrite
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.TimelineLifeEvents
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.prefixCharacters

/** Which life event the sheet edits. */
sealed interface LifeEventEditTarget {
    val id: String

    /** A new one, on this day (`YYYY-MM-DD`). */
    data class New(val day: String) : LifeEventEditTarget {
        override val id: String get() = "new"
    }

    data class Edit(override val id: String) : LifeEventEditTarget
}

/** The `@State` of [LifeEventSheet], its read and its writes. */
class LifeEventSheetState(
    private val events: TimelineLifeEvents,
    private val target: LifeEventEditTarget,
    /** The timeline changed and is to be read again. */
    private val changed: suspend () -> Unit,
) {
    var draft: LifeEventDraft? by mutableStateOf((target as? LifeEventEditTarget.New)?.let { LifeEventDraft.of(day = it.day) })
    private var initial: LifeEventDraft? by mutableStateOf(draft)
    var event: LifeEvent? by mutableStateOf(null)
        private set
    private val filing = RecordFiling<LifeEventWrite, LifeEvent>()
    var error: String? by mutableStateOf(null)
        private set
    var isMissing by mutableStateOf(false)
        private set

    val isNew: Boolean get() = target is LifeEventEditTarget.New
    val isDirty: Boolean get() = draft != initial
    val canSave: Boolean get() = draft?.canSave == true

    fun change(edit: LifeEventDraft.() -> LifeEventDraft) {
        draft = draft?.edit()
    }

    suspend fun loadEvent() {
        if (target !is LifeEventEditTarget.Edit || draft != null) return
        val found = events.event(id = target.id)
        if (found == null) {
            isMissing = true
            return
        }
        event = found
        val start = LifeEventDraft.of(found)
        initial = start
        draft = start
    }

    /** True when the event went out and the sheet may close. */
    suspend fun save(): Boolean {
        error = null
        val draft = draft ?: return false
        val event = event
        val outcome = if (event != null) {
            draft.patch(event)?.let { events.update(id = event.id, patch = it) }
        } else {
            draft.createBody()?.let { file(it, of = draft) }
        }
        return settle(outcome)
    }

    /** Files a new event; one an earlier try had filed is brought to [of]. */
    private suspend fun file(body: LifeEventWrite, of: LifeEventDraft): TimelineLifeEvents.Outcome? {
        var outcome: TimelineLifeEvents.Outcome? = null
        filing.save(
            body,
            create = { wanted, attempt ->
                var landed: LifeEvent? = null
                outcome = events.create(wanted, attempt) { landed = it }
                landed
            },
            amend = { landed ->
                of.patch(landed)?.let { patch ->
                    outcome = events.update(id = landed.id, patch = patch)
                    landed.takeIf { outcome == TimelineLifeEvents.Outcome.Done }
                }
            },
        )
        return outcome
    }

    /** True when it is gone and the sheet may close. */
    suspend fun delete(event: LifeEvent): Boolean {
        error = null
        return settle(events.delete(id = event.id))
    }

    /** Null: the form had nothing to send. */
    private fun settle(outcome: TimelineLifeEvents.Outcome?): Boolean = when (outcome) {
        TimelineLifeEvents.Outcome.Done -> {
            // The page reads again behind the closing sheet.
            Task { changed() }
            true
        }
        is TimelineLifeEvents.Outcome.Failed -> {
            error = outcome.sentence
            false
        }
        null -> false
    }
}

/**
 * Add or edit a life event: a move, a birth, a new job, a loss. The date is as
 * exact as the person knows it, a day, a month or a year. An edit reads the
 * event first, because the timeline's mark carries neither its note nor its kind
 * in full. Delete stands at the foot and asks first; the server has no way back
 * for it.
 */
@Composable
fun LifeEventSheet(state: LifeEventSheetState) = with(state) {
    HLSheetScaffold(
        localizedString(if (isNew) "lifeEvents.add" else "lifeEvents.edit"),
        action = if (isNew) HLSheetAction.add(isEnabled = canSave) { save() } else HLSheetAction.save(isEnabled = canSave) { save() },
        isDirty = isDirty,
    ) {
        HLForm(Modifier.testTag("lifeEvents.sheet")) {
            val shown = draft
            if (shown != null) {
                WhatSection(state, shown)
                WhenSection(state, shown)
                NoteSection(state, shown)
                event?.let { DeleteSection(state, it) }
            } else if (isMissing) {
                HLEmptyState(TimelineWording.symbol(forLane = TimelineLaneKey.life), localizedString("lifeEvents.notFound"))
            } else {
                HLAsyncListSkeletonRows()
            }
            error?.let { Section { HLFormErrorText(it) } }
        }
    }
    LaunchedEffect(state) { loadEvent() }
}

@Composable
private fun WhatSection(state: LifeEventSheetState, draft: LifeEventDraft) = Section {
    HLFormField(localizedString("lifeEvents.fields.title")) {
        TextField(
            localizedString("lifeEvents.fields.titlePlaceholder"), draft.title,
            { state.change { settingTitle(it.prefixCharacters(LifeEventDraft.titleLimit)) } }, Modifier.testTag("lifeEvents.field.title"),
        )
    }
    HLFormPicker(
        localizedString("lifeEvents.fields.category"), draft.category, { state.change { settingCategory(it) } },
        (if (draft.category == null) listOf(null) else emptyList()) + LifeEventCategory.entries, Modifier.testTag("lifeEvents.field.category"),
    ) { it?.label ?: localizedString("lifeEvents.fields.choose") }
}

@Composable
private fun WhenSection(state: LifeEventSheetState, draft: LifeEventDraft) = Section(
    footer = if (draft.endsBeforeStart) { { Text(localizedString("lifeEvents.errors.endBeforeStart")) } } else null,
) {
    HLAdaptiveSegmentedPicker(
        localizedString("lifeEvents.fields.precision"), listOf(LifeEventPrecision.day, LifeEventPrecision.month, LifeEventPrecision.year),
        draft.precision, { state.change { settingPrecision(it) } },
        label = {
            localizedString(
                when (it) {
                    LifeEventPrecision.day -> "lifeEvents.precision.DAY"
                    LifeEventPrecision.month -> "lifeEvents.precision.MONTH"
                    LifeEventPrecision.year -> "lifeEvents.precision.YEAR"
                },
            )
        },
    )
    LifeEventDateRows(localizedString("lifeEvents.fields.when"), draft.precision, draft.start) { state.change { settingStart(it) } }
    HLSettingsToggleRow(
        title = localizedString("lifeEvents.fields.isPeriod"), description = null, isOn = draft.end != null,
        onChange = { isPeriod -> state.change { settingEnd(if (isPeriod) start else null) } }, accessibilityID = "lifeEvents.field.isPeriod",
    )
    draft.end?.let { end -> LifeEventDateRows(localizedString("lifeEvents.fields.endDate"), draft.precision, end) { state.change { settingEnd(it) } } }
}

@Composable
private fun NoteSection(state: LifeEventSheetState, draft: LifeEventDraft) = Section(footer = { Text(localizedString("lifeEvents.privacy")) }) {
    HLFormField(localizedString("lifeEvents.fields.note")) {
        TextField(
            localizedString("Optional"), draft.note, { state.change { settingNote(it.prefixCharacters(LifeEventDraft.noteLimit)) } },
            Modifier.testTag("lifeEvents.field.note"), growsVertically = true, minLines = 2, maxLines = 8,
        )
    }
}

@Composable
private fun DeleteSection(state: LifeEventSheetState, event: LifeEvent) = Section {
    val dismiss = LocalDismiss.current
    HLDeleteButton(
        HLDeleteButton.Form.row,
        HLDeleteAction.confirmed(title = localizedString("lifeEvents.deleteConfirm.title"), message = localizedString("lifeEvents.deleteConfirm.body")) {
            if (state.delete(event)) dismiss()
        },
        Modifier.testTag("lifeEvents.delete"), title = localizedString("lifeEvents.delete"),
    )
}

/** One date at its precision: the date picker for a day, a month and a year, or a year alone. */
@Composable
private fun LifeEventDateRows(title: String, precision: LifeEventPrecision, key: String, onChange: (String) -> Unit) {
    val parts = remember(key) { TimelineDay.components(TimelineDay.number(key) ?: 0) }
    fun key(year: Int, month: Int): String = TimelineDay.key(TimelineDay.number(year = year, month = month, day = 1))

    @Composable
    fun YearPicker(title: String) = HLFormPicker(title, parts.year, { onChange(key(year = it, month = parts.month)) }, LifeEventDraft.years(including = parts.year)) { "$it" }
    when (precision) {
        LifeEventPrecision.day -> DatePicker(
            CalendarDate.localDay(key, calendar = Calendar.current) ?: HLClock.now(),
            { onChange(CalendarDate.key(forPicked = it, calendar = Calendar.current)) },
            displayedComponents = setOf(DatePickerComponent.date),
            earliest = TimelineDay.date(TimelineDay.number(year = LifeEventDraft.firstYear, month = 1, day = 1)),
            latest = TimelineDay.date(TimelineDay.number(year = LifeEventDraft.lastYear(), month = 12, day = 31)),
        ) { HLRowTitle(title) }
        LifeEventPrecision.month -> {
            HLFormPicker(title, parts.month, { onChange(key(year = parts.year, month = it)) }, (1..12).toList()) { month ->
                HLDateFormat.month(TimelineDay.date(TimelineDay.number(year = 2000, month = month, day = 1)), abbreviated = false)
            }
            YearPicker(localizedString("lifeEvents.precision.YEAR"))
        }
        LifeEventPrecision.year -> YearPicker(title)
    }
}
// inlined: bind, text: LifeEventSheetState.change
// inlined: dayRange, parts, yearPicker: LifeEventDateRows
// inlined: hlFreeAreaListRow: the empty state stands alone on the sheet

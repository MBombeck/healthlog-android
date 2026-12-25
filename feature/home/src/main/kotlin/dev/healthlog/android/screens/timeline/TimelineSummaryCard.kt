package dev.healthlog.android.screens.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.util.localized

object TimelineSummaryCard {
    /** The day a step up or down picks from the stretch that begins at [from]: never outside the window and never after today. */
    fun step(forward: Boolean, from: Int, bucket: TimelineBucket, window: TimelineWindow, today: Int): Int =
        minOf(maxOf(if (forward) TimelineDay.bucketAfter(from, bucket) else from - 1, window.from), minOf(window.to, today))

    /** The stretch by its name, in full. */
    fun title(from: Int, bucket: TimelineBucket): String {
        val date = TimelineDay.date(from)
        return when (bucket) {
            TimelineBucket.day -> HLDateFormat.date(date, style = HLDateFormat.Style.long)
            TimelineBucket.week -> localized("timeline.selection.week %@", HLDateFormat.date(date, style = HLDateFormat.Style.long))
            TimelineBucket.month -> HLDateFormat.monthYear(date)
            TimelineBucket.quarter -> localized(
                "timeline.selection.range %@ %@",
                HLDateFormat.month(date, abbreviated = false),
                HLDateFormat.monthYear(TimelineDay.date(TimelineDay.bucketAfter(from, TimelineBucket.quarter) - 1)),
            )
        }
    }

    fun countText(count: Int, symptom: Boolean): String = when {
        symptom && count == 1 -> localized("timeline.symptoms.daysOne")
        symptom -> localized("timeline.symptoms.days %lld", count)
        count == 1 -> localized("timeline.values.readingsOne")
        else -> localized("timeline.values.readings %lld", count)
    }

    fun readingDetail(point: TimelineLabPoint): String {
        val day = TimelineDay.number(point.date)?.let(TimelineAccessibility::day) ?: point.date
        return when (point.rangeStatus) {
            LabRangeStatus.above -> localized("timeline.labs.above %@", day)
            LabRangeStatus.below -> localized("timeline.labs.below %@", day)
            else -> day
        }
    }
}

/**
 * The chosen stretch under the board: its name, what happened in it and the mean
 * of every line. Before a day is picked one line says how to pick one. TalkBack
 * steps from stretch to stretch with the actions of the heading.
 *
 * @param openLifeEvent null where the person may not edit them
 */
@Composable
fun TimelineSummaryCard(store: TimelineStore, read: TimelineRead, wording: TimelineWording, modifier: Modifier = Modifier, openLifeEvent: ((String) -> Unit)? = null) {
    val day = store.summaryDay ?: return
    val summary = TimelineSummary.make(read, day, today = store.today, hidden = store.hiddenLanes)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        if (store.selectedDay == null) Text(localizedString("timeline.selection.hint"), HLTextRole.note)
        // Without a card, so the board keeps the room.
        Column(Modifier.fillMaxWidth().testTag("timeline.summary"), Arrangement.spacedBy(HLSpace.sm)) {
            Text(
                TimelineSummaryCard.title(from = summary.from, bucket = summary.bucket), HLTextRole.cardTitle,
                Modifier.testTag("timeline.summary.title").semantics { heading() }.timelineSteps(store, summary.from, summary.bucket),
            )
            if (summary.isEmpty) Text(localizedString("timeline.selection.empty"), HLTextRole.emptyMessage)
            if (summary.entries.isNotEmpty()) {
                HLFlowLayout(spacing = HLSpace.sm, lineSpacing = HLSpace.sm) {
                    for (entry in summary.entries) {
                        key(entry.id) {
                            if (entry.item.kind == TimelineItemKind.lifeEvent && openLifeEvent != null) {
                                Button({ openLifeEvent(entry.item.id) }, Modifier.testTag("timeline.summary.lifeEvent"), style = hlPressable()) {
                                    TimelineEntryChip(entry, wording, isEditable = true)
                                }
                            } else {
                                TimelineEntryChip(entry, wording)
                            }
                        }
                    }
                }
            }
            // Name and value stay within a reading width, never a screen apart.
            Values(summary, store, wording)
        }
    }
}

/** `accessibilityAdjustableAction`: the next and the previous stretch as actions of the name. */
@Composable
internal fun Modifier.timelineSteps(store: TimelineStore, from: Int, bucket: TimelineBucket): Modifier {
    val next = localizedString("hl.stepper.next")
    val previous = localizedString("hl.stepper.previous")
    fun step(forward: Boolean): Boolean {
        store.selectedDay = TimelineSummaryCard.step(forward, from = from, bucket = bucket, window = store.window, today = store.today)
        return true
    }
    return semantics {
        customActions = listOf(CustomAccessibilityAction(next) { step(forward = true) }, CustomAccessibilityAction(previous) { step(forward = false) })
    }
}

@Composable
private fun Values(summary: TimelineSummary, store: TimelineStore, wording: TimelineWording) {
    val means = summary.values.filter { store.isShown(it.key) }
    if (means.isEmpty() && summary.readings.isEmpty()) return
    Column(Modifier.widthIn(max = HLLayout.readableWidth).fillMaxWidth()) {
        for (value in means) {
            key(value.id) {
                TimelineSummaryValueRow(
                    title = wording.title(forValue = value.key),
                    value = value.mean?.let { wording.value(it, key = value.key) },
                    detail = if (value.mean == null) null else TimelineSummaryCard.countText(value.count, symptom = value.key.startsWith("symptom:")),
                    color = TimelinePalette.color(forValue = value.key),
                )
            }
        }
        for (reading in summary.readings) {
            key(reading.id) {
                TimelineSummaryValueRow(
                    title = wording.title(forValue = reading.key),
                    value = wording.value(reading.point.value, key = reading.key),
                    detail = TimelineSummaryCard.readingDetail(reading.point),
                    color = TimelinePalette.color(forValue = reading.key),
                )
            }
        }
    }
}

/** One entry of the stretch: the colour of its lane, the name and when. [isEditable] shows that a tap opens it. */
@Composable
fun TimelineEntryChip(entry: TimelineSummary.Entry, wording: TimelineWording, modifier: Modifier = Modifier, isEditable: Boolean = false) = Row(
    modifier.background(HLSurface.secondary, Capsule).padding(horizontal = HLSpace.md, vertical = HLSpace.chip).semantics(mergeDescendants = !isEditable) {},
    Arrangement.spacedBy(HLSpace.chip), Alignment.CenterVertically,
) {
    Box(Modifier.size(6.dp).background(TimelinePalette.color(forLane = entry.lane), Circle).clearAndSetSemantics {})
    Text(entryText(entry, wording), HLTextRole.note, Modifier.weight(1f, fill = false), lineLimit = 2)
    if (isEditable) Image(HLRowEdit.symbol, Modifier.clearAndSetSemantics {}, HLTextRole.note.font, HLTextRole.note.color)
}

private fun entryText(entry: TimelineSummary.Entry, wording: TimelineWording): String {
    val item = entry.item
    val name = if (item.kind == TimelineItemKind.pause) localized("timeline.selection.paused %@", item.label) else wording.words(item)
    val start = item.precision.text(item.start)
    val end = item.end
    val span = when {
        item.open -> localized("timeline.selection.since %@", start)
        end != null && end != item.start -> localized("timeline.selection.range %@ %@", start, item.precision.text(end))
        else -> start
    }
    return "$name, $span"
}

/** One line in the stretch: its colour, its name, how many readings stand behind it, and at the end its value. */
@Composable
fun TimelineSummaryValueRow(title: String, value: String?, detail: String?, color: Color, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().padding(vertical = HLSpace.xxs).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm)) {
        Tick(color)
        Row(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.sm)) {
            Text(title, HLTextRole.factValue, Modifier.alignByBaseline(), lineLimit = 1)
            if (detail != null) Text(detail, HLTextRole.rowStatus, Modifier.weight(1f).alignByBaseline(), lineLimit = 1)
        }
        Text(value ?: localizedString("timeline.values.noValue"), if (value == null) HLTextRole.rowStatus else HLTextRole.rowValue, lineLimit = 1)
    }
// omitted: contentTransition, accessibilityHint, lifeEvents_edit, timeline_selection_accessibilityHint: TalkBack reads the names of the actions
// inlined: heading, content, chip, layoutPriority: in the card and in the row
// inlined: snappy 0.2, numericText: HlNumericChange
// inlined: size 10, size 3: the dots of the legend in one pass
// omitted: lifeevents_edit, timeline_selection_accessibilityhint: TalkBack reads the names of the actions

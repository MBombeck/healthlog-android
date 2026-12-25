package dev.healthlog.android.screens.dashboard

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLHomeCardStack
import dev.healthlog.android.designsystem.HLHomeRowLabels
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HlSwipeActions
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/** The main action of a row of "To do today", pulled to the left. */
sealed interface TodayToDoMain {
    /** The next open dose is marked taken. */
    data object TakeNextDose : TodayToDoMain
    data class Perform(val action: DailyPriorityItem.Action) : TodayToDoMain

    /** A hint with nothing to do is put away on the server. */
    data class Hide(val itemKey: String) : TodayToDoMain

    val title: String
        get() = when (this) {
            TakeNextDose -> localized("Taken")
            is Perform -> TodayHeroCopy.actionLabel(action.labelKey)
            is Hide -> localized("Hide")
        }

    val systemImage: String
        get() = when (this) {
            TakeNextDose -> "checkmark"
            is Perform -> "arrow.forward"
            is Hide -> "eye.slash"
        }

    /** A taken dose changes the row, the next one moves up. */
    val keepsRow: Boolean
        get() = this == TakeNextDose
}

/** What a tap on a row opens. */
sealed interface TodayToDoTap {
    data object ShowIntakes : TodayToDoTap
    data class Perform(val action: DailyPriorityItem.Action) : TodayToDoTap
}

/** "Later" on a row: a medication comes back after an hour, every other row with the next day. Kept on the phone until the sign-out. */
object TodayToDoSnooze {
    enum class Span { hour, untilTomorrow }

    val medicationHold: Duration = 1.hours

    fun span(`for`: TodayMorningPresentation.ToDoEntry): Span = when (`for`) {
        is TodayMorningPresentation.ToDoEntry.Fact -> if (`for`.row.isMedications) Span.hour else Span.untilTomorrow
        is TodayMorningPresentation.ToDoEntry.Hint -> if (`for`.item.kindToken == DailyPriorityItem.Kind.doseWindow) Span.hour else Span.untilTomorrow
    }

    /** When a row put off at [now] comes back. */
    fun until(span: Span, now: Instant, calendar: Calendar = Calendar.current): Instant = when (span) {
        Span.hour -> now.plusMillis(medicationHold.inWholeMilliseconds)
        Span.untilTomorrow -> calendar.dateByAddingDays(1, to = calendar.startOfDay(now))
    }

    /** The rows without a hold that still runs. */
    fun visible(entries: List<TodayMorningPresentation.ToDoEntry>, holds: Map<String, Instant>, now: Instant): List<TodayMorningPresentation.ToDoEntry> =
        entries.filter { entry -> holds[entry.baseID]?.let { it <= now } ?: true }
}

/** What a row asks its page to do. */
sealed interface TodayToDoCommand {
    data class Open(val tap: TodayToDoTap, val entry: TodayMorningPresentation.ToDoEntry) : TodayToDoCommand
    data class Main(val main: TodayToDoMain, val entry: TodayMorningPresentation.ToDoEntry) : TodayToDoCommand
    data class Later(val entry: TodayMorningPresentation.ToDoEntry, val span: TodayToDoSnooze.Span) : TodayToDoCommand

    /** One of the answers of a check-in. */
    data class Answer(val item: DailyPriorityItem, val action: DailyPriorityItem.Action) : TodayToDoCommand
}

/** The medications open the sheet of the doses, a hint with one action that action. A fact without a page and a hint with answers open nothing. */
fun TodayMorningPresentation.tap(`for`: TodayMorningPresentation.ToDoEntry): TodayToDoTap? = when (`for`) {
    is TodayMorningPresentation.ToDoEntry.Fact -> TodayToDoTap.ShowIntakes.takeIf { `for`.row.isMedications }
    is TodayMorningPresentation.ToDoEntry.Hint ->
        (PriorityRailCardAffordance.resolve(`for`.item.boundedActions) as? PriorityRailCardAffordance.WholeCard)?.let { TodayToDoTap.Perform(it.action) }
}

fun TodayMorningPresentation.main(`for`: TodayMorningPresentation.ToDoEntry, canTakeDose: Boolean): TodayToDoMain? = when (`for`) {
    is TodayMorningPresentation.ToDoEntry.Fact -> TodayToDoMain.TakeNextDose.takeIf { `for`.row.isMedications && canTakeDose }
    is TodayMorningPresentation.ToDoEntry.Hint -> {
        val item = `for`.item
        val affordance = PriorityRailCardAffordance.resolve(item.boundedActions)
        when {
            item.kindToken == DailyPriorityItem.Kind.doseWindow && canTakeDose -> TodayToDoMain.TakeNextDose
            affordance is PriorityRailCardAffordance.WholeCard -> TodayToDoMain.Perform(affordance.action)
            // Its answers stand under the row.
            affordance is PriorityRailCardAffordance.Buttons -> null
            else -> item.itemKey?.takeIf { item.isDismissible }?.let { TodayToDoMain.Hide(it) }
        }
    }
}

/** The answers that stand under a row, the check-in of the coach. */
fun TodayMorningPresentation.answers(`for`: TodayMorningPresentation.ToDoEntry): List<DailyPriorityItem.Action> =
    (`for` as? TodayMorningPresentation.ToDoEntry.Hint)
        ?.let { PriorityRailCardAffordance.resolve(it.item.boundedActions) as? PriorityRailCardAffordance.Buttons }?.actions.orEmpty()

/** "To do today": the title over one line for each thing. Three stand, a link under the card unfolds the rest. */
@Composable
fun TodayMorningToDoCard(
    title: String,
    entries: List<TodayMorningPresentation.ToDoEntry>,
    onCommand: (TodayToDoCommand) -> Unit,
    modifier: Modifier = Modifier,
    coachActionInFlight: Boolean = false,
    canTakeDose: Boolean = false,
) {
    if (entries.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier.testTag("dashboard.morning.toDo"), verticalArrangement = Arrangement.spacedBy(HLSpace.xs), horizontalAlignment = Alignment.CenterHorizontally) {
        HLCard(modifier = Modifier.animateContentSize(hlAnimation(swiftUISmooth(0.3, visibilityThreshold = IntSize(1, 1))))) {
            HLHomeCardStack(title) {
                Column(verticalArrangement = Arrangement.spacedBy(HLLayout.homeRowSpacing)) {
                    for (row in TodayMorningPresentation.identifiedToDoEntries(entries, expanded)) {
                        key(row.id) { TodayToDoRow(row.entry, onCommand, canTakeDose = canTakeDose, answersPending = coachActionInFlight) }
                    }
                }
            }
        }
        if (TodayMorningPresentation.toDoFolds(entries)) {
            HLLinkButton(
                localizedString(if (expanded) "daily.morning.toDo.showFewer" else "daily.morning.toDo.showMore"),
                Modifier.testTag("dashboard.morning.toDo.more"),
                isExpanded = expanded,
            ) { expanded = !expanded }
        }
    }
}

/** A row: a tap opens its page, pulled to the right it is put off, pulled to the left its main action runs. */
@Composable
fun TodayToDoRow(
    entry: TodayMorningPresentation.ToDoEntry,
    onCommand: (TodayToDoCommand) -> Unit,
    modifier: Modifier = Modifier,
    canTakeDose: Boolean = false,
    answersPending: Boolean = false,
) {
    val main = TodayMorningPresentation.main(`for` = entry, canTakeDose = canTakeDose)
    val limits = PriorityRailCard.LineLimits.resolve(LocalDynamicTypeSize.current.isAccessibilitySize)
    val labels = @Composable { modifier: Modifier ->
        HLHomeRowLabels(entry.title, entry.meta, modifier.fillMaxWidth(), titleLineLimit = limits.title, metaLineLimit = limits.body)
    }
    // One stop for a screen reader. Inside a button they belong to the button, which has no name otherwise.
    val alone = Modifier.semantics(mergeDescendants = true) {}
    HlSwipeActions(
        leading = HLSwipeAction(localizedString("daily.action.later"), "clock") { onCommand(TodayToDoCommand.Later(entry, TodayToDoSnooze.span(`for` = entry))) },
        trailing = main?.let { HLSwipeAction(it.title, it.systemImage, keepsRow = it.keepsRow) { onCommand(TodayToDoCommand.Main(it, entry)) } },
    ) { swipe ->
        val row = modifier.then(swipe).testTag("dashboard.morning.toDo.row")
        val answers = TodayMorningPresentation.answers(`for` = entry)
        val tap = TodayMorningPresentation.tap(`for` = entry)
        when {
            answers.isNotEmpty() && entry is TodayMorningPresentation.ToDoEntry.Hint -> Column(row, verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                labels(alone)
                AnswerButtons(answers, answersPending) { onCommand(TodayToDoCommand.Answer(entry.item, it)) }
            }
            tap != null -> SwipeAwareButton({ onCommand(TodayToDoCommand.Open(tap, entry)) }, row, style = hlPressable()) { labels(Modifier) }
            else -> Box(row) { labels(alone) }
        }
    }
}
// inlined: meta, title, railKind: members of ToDoEntry and TodayMorningPresentation
// inlined: content, labels: inside TodayToDoRow
// omitted: easeOut 0.2: under reduced motion the rows change at once, as everywhere in this app
// inlined: HLButtonRow, HLButton: AnswerButtons
// inlined: HLLayout.homeRowSpacing 1 of 2: half the gap belongs to each row, so nothing reaches outwards

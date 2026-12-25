package dev.healthlog.android.screens.dashboard

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ButtonStyle
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonRow
import dev.healthlog.android.designsystem.HLButtonRowSize
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.HlSwipeToDismiss
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalHlSwipeIsActive
import dev.healthlog.android.designsystem.PlainButtonStyle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.models.sameTimeBaseline
import dev.healthlog.android.screens.timeline.symbol

/** What a hint offers to tap, decided from its actions alone. */
sealed interface PriorityRailCardAffordance {
    data object None : PriorityRailCardAffordance

    /** One action: the whole card is the button. */
    data class WholeCard(val action: DailyPriorityItem.Action) : PriorityRailCardAffordance

    /** Two or three: buttons under the text. */
    data class Buttons(val actions: List<DailyPriorityItem.Action>) : PriorityRailCardAffordance

    val accessibilityHint: String?
        get() = (this as? WholeCard)?.let { TodayHeroCopy.actionLabel(it.action.labelKey) }

    companion object {
        fun resolve(actions: List<DailyPriorityItem.Action>): PriorityRailCardAffordance = when (actions.size) {
            0 -> None
            1 -> WholeCard(actions[0])
            else -> Buttons(actions)
        }
    }
}

object TodayHeroWorthALookSection {
    fun isShown(items: List<DailyPriorityItem>): Boolean = items.isNotEmpty()

    /** One identity for each hint, so the cards under a hidden one move up instead of being drawn anew. */
    fun cardIDs(items: List<DailyPriorityItem>): List<String> =
        TodayMorningPresentation.uniqueIDs(items.mapIndexed { index, item -> if (item.itemKey.isNullOrEmpty()) "index:$index" else "key:${item.itemKey}" })
}

/** The hints as a section of their own under the hero: the header, then one slim card for each. Nothing without a hint. */
@Composable
fun TodayHeroWorthALookSection(
    items: List<DailyPriorityItem>,
    onAction: (DailyPriorityItem, DailyPriorityItem.Action) -> Unit,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier,
    coachActionInFlight: Boolean = false,
) {
    if (!TodayHeroWorthALookSection.isShown(items)) return
    HlContainerGap(HLLayout.cardGap) {
        Column(
            modifier.testTag("dashboard.todayHero.worthALook").animateContentSize(hlAnimation(swiftUISmooth(0.3, visibilityThreshold = IntSize(1, 1)))),
            verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap),
        ) {
            HLSectionHeader(TodayHeroCopy.worthALook, Modifier.redactable(), rank = HLSectionRank.area)
            for ((id, item) in TodayHeroWorthALookSection.cardIDs(items).zip(items)) {
                key(id) {
                    PriorityRailCard(
                        item,
                        actionsPending = item.kindToken == DailyPriorityItem.Kind.coachCheckin && coachActionInFlight,
                        onAction = { onAction(item, it) },
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }
}

object PriorityRailCard {
    /** A hint is a sentence whose statement must not be cut: two lines under a title of one. At the accessibility sizes nothing is cut. */
    data class LineLimits(val title: Int?, val body: Int?) {
        companion object {
            fun resolve(isAccessibilitySize: Boolean): LineLimits = if (isAccessibilitySize) LineLimits(null, null) else LineLimits(title = 1, body = 2)
        }
    }

    /** A kind this app does not know has no symbol, and its column stays empty. */
    fun symbol(`for`: DailyPriorityItem.Kind?): String? = when (`for`) {
        DailyPriorityItem.Kind.doseWindow -> "pills.fill"
        DailyPriorityItem.Kind.preventiveCare -> "calendar.badge.clock"
        DailyPriorityItem.Kind.syncIssue -> "arrow.triangle.2.circlepath"
        DailyPriorityItem.Kind.coachCheckin -> "message"
        DailyPriorityItem.Kind.milestone -> "medal"
        DailyPriorityItem.Kind.ecgNewRecording -> "waveform.path.ecg"
        DailyPriorityItem.Kind.tensionWindow -> "waveform.path"
        DailyPriorityItem.Kind.sameTimeBaseline -> "figure.walk"
        DailyPriorityItem.Kind.upcomingVisit -> "stethoscope"
        null -> null
    }

    /** The status is a colour of the symbol and nothing else. */
    fun statusTint(status: DailyPriorityItem.Status?): Color = when (status) {
        DailyPriorityItem.Status.success -> HLColor.statusOK
        DailyPriorityItem.Status.warning -> HLColor.statusWarn
        DailyPriorityItem.Status.destructive -> HLColor.statusBad
        DailyPriorityItem.Status.info, null -> HLText.secondary
    }
}

/** One hint: the symbol of its kind, the title and the text of the server. One action makes the card a button; what may be hidden is pulled to a side. */
@Composable
fun PriorityRailCard(
    item: DailyPriorityItem,
    onAction: (DailyPriorityItem.Action) -> Unit,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier,
    actionsPending: Boolean = false,
) {
    val dismissKey = item.itemKey.takeIf { item.isDismissible }
    val affordance = PriorityRailCardAffordance.resolve(item.boundedActions)
    // One stop for a screen reader. Inside a button it belongs to the button, which has no name otherwise.
    val alone = Modifier.semantics(mergeDescendants = true) {}
    HlSwipeToDismiss(isEnabled = dismissKey != null, onDismiss = { dismissKey?.let(onDismiss) }) { card ->
        when (affordance) {
            is PriorityRailCardAffordance.WholeCard -> SwipeAwareButton(
                { onAction(affordance.action) },
                modifier.then(card).tapHint(affordance.accessibilityHint).testTag("dashboard.todayHero.worthALook.card"),
                enabled = affordance.action.href != null || !actionsPending,
                style = hlPressable(HLPressableButtonStyle.Hover.lift),
            ) { HLCard { HintRow(item) } }
            is PriorityRailCardAffordance.Buttons -> HLCard(modifier = modifier.then(card)) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    HintRow(item, alone)
                    AnswerButtons(affordance.actions, actionsPending, onAction)
                }
            }
            PriorityRailCardAffordance.None -> HLCard(modifier = modifier.then(card)) { HintRow(item, alone) }
        }
    }
}

@Composable
private fun HintRow(item: DailyPriorityItem, modifier: Modifier = Modifier) {
    val large = LocalDynamicTypeSize.current.isAccessibilitySize
    val limits = PriorityRailCard.LineLimits.resolve(large)
    val glyph = @Composable { HLRowGlyph(PriorityRailCard.symbol(item.kindToken), tint = PriorityRailCard.statusTint(item.statusToken), modifier = Modifier.redactable()) }
    val labels = @Composable { modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
            Text(item.title, Modifier.redactable(), font = HLRowTitle.font, foregroundStyle = HLText.primary, lineLimit = limits.title)
            item.body?.ifEmpty { null }?.let { Text(it, HLTextRole.rowSubtitle, Modifier.redactable(), lineLimit = limits.body) }
        }
    }
    Box(
        modifier.fillMaxWidth().heightIn(min = HLRowMetrics.minHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        // At the accessibility sizes the symbol stands above the text, like every row.
        if (large) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                glyph()
                labels(Modifier)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap), verticalAlignment = Alignment.Top) {
                glyph()
                labels(Modifier.weight(1f))
            }
        }
    }
}

/** The two or three answers of a check-in: equal small buttons, one under the other where the words no longer fit. */
@Composable
internal fun AnswerButtons(actions: List<DailyPriorityItem.Action>, pending: Boolean, onAction: (DailyPriorityItem.Action) -> Unit) =
    HLButtonRow(size = HLButtonRowSize.small) {
        for (action in actions) {
            HLButton(
                TodayHeroCopy.actionLabel(action.labelKey), variant = HLButton.Variant.secondary,
                enabled = action.href != null || !pending,
            ) { onAction(action) }
        }
    }

/** A button inside a card that can be pulled: the touch that ends a pull is no tap. */
@Composable
fun SwipeAwareButton(
    action: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: ButtonStyle = PlainButtonStyle,
    label: @Composable () -> Unit,
) {
    val swipeIsActive by rememberUpdatedState(LocalHlSwipeIsActive.current)
    Button({ if (!swipeIsActive) action() }, modifier, enabled, style, label = label)
}
// omitted: rowIndicator: no hint draws a sign at its end
// omitted: framed: "To do today" draws its rows itself
// inlined: card, surface, row, glyph, labels, actionsRow: inside PriorityRailCard, HintRow and AnswerButtons
// omitted: easeOut 0.2: under reduced motion the rows change at once, as everywhere in this app

package dev.healthlog.android.screens.dashboard

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.healthlog.android.components.notice
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAskRowBudget
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLCompactActionPair
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLSwipeToDismiss
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlSwipeActions
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberTextWidth
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.screens.timeline.symbol
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.localized
import kotlin.math.ceil

/** What stands in the form of this card. Only the asks of the day are named "To do today"; a notice speaks with its title. */
enum class TodayAsksGroup {
    asks, notice,
    ;

    val identifier: String
        get() = if (this == asks) "dashboard.asks" else "dashboard.notice"
}

/** How the rows stand, from measured widths. */
object TodayAsksLayout {
    enum class Form {
        /** The title over the state, the two buttons at the end. */
        oneLine,

        /** The title, the text, the buttons, one under the other. */
        stacked,
    }

    /** One line where every state of the card fits whole beside the buttons, else the whole card stacks, so its rows keep one shape. */
    fun form(rowWidth: Dp, widestMeta: Dp, pairWidth: Dp, isAccessibilitySize: Boolean): Form = when {
        isAccessibilitySize -> Form.stacked
        rowWidth <= 0.dp -> Form.oneLine
        ceil(widestMeta.value).dp <= HLAskRowBudget.textRoom(rowWidth = rowWidth, pairWidth = pairWidth) -> Form.oneLine
        else -> Form.stacked
    }

    /** The pair, or one button where no ask of the card has a second. */
    fun buttonsWidth(asks: List<DailyAsk>, buttonWidth: Dp): Dp = HLCompactActionPair.pairWidth(buttonWidth, hasSecondary = asks.any { it.secondaryAction != null })

    /** No lines between the rows; stacked they are taller and stand further apart. */
    fun rowSpacing(form: Form): Dp = if (form == Form.oneLine) HLSpace.sm else HLLayout.cardGap

    /** How far a title on one line may shrink before it is cut. */
    const val titleMinimumScale = 0.85f
}

object TodayAsksPresentation {
    /** An overdue dose. */
    fun isSafety(ask: DailyAsk): Boolean = ask.tier == "safety"

    fun metaStyle(ask: DailyAsk): Color = if (isSafety(ask)) HLColor.statusWarn else HLText.secondary

    fun ids(asks: List<DailyAsk>): List<String> = TodayMorningPresentation.uniqueIDs(asks.map { it.itemKey })

    fun label(action: DailyPriorityItem.Action): String = TodayHeroCopy.actionLabel(action.labelKey)

    /** The offer of a week of blood pressure is a consent and answers "Yes" and "No", whatever the server calls it. */
    fun label(action: DailyPriorityItem.Action, of: DailyAsk): String = when {
        of.kindToken != DailyAsk.Kind.bloodPressureWeekOffer -> label(action)
        action == of.primaryAction -> localized("admin.pushRelay.question.yes")
        else -> localized("admin.pushRelay.question.no")
    }

    /** A clock where the row comes back, else the sign of putting a card away. */
    fun swipeSymbol(action: DailyPriorityItem.Action): String = if (action.labelKey == "daily.action.later") "clock" else HLSwipeToDismiss.symbol

    /** The state in the words of the server. */
    fun meta(ask: DailyAsk): String? = ask.body

    /** A whole address as it is, a path under the address of the server. */
    fun webURL(href: String, server: URL?): String? = when {
        href.startsWith("https://") || href.startsWith("http://") -> href
        href.startsWith("/") -> server?.resolve(href)?.toString()
        else -> null
    }

    fun accessibilityLabel(ask: DailyAsk): String = listOfNotNull(ask.title, meta(ask)).joinToString(". ")
}

/**
 * What today asks of the person, and no card when it asks nothing. The rows,
 * their order and how long a "later" holds are the policy of the server. One
 * row for each: the title over its state, and two small buttons at the end.
 * A pull on a row does what its "Later" does.
 */
@Composable
fun TodayAsksCard(
    asks: List<DailyAsk>,
    onAction: (DailyAsk, DailyPriorityItem.Action) -> Unit,
    modifier: Modifier = Modifier,
    /** The asks whose action is under way: their buttons wait. */
    pendingKeys: Set<String> = emptySet(),
    group: TodayAsksGroup = TodayAsksGroup.asks,
) {
    if (asks.isEmpty()) return
    val textWidth = rememberTextWidth(HLTextRole.rowSubtitle.font)
    val buttonWidth = scaledMetric(HLCompactActionPair.buttonWidth, relativeTo = Font.TextStyle.caption)
    val widestMeta = asks.maxOf { textWidth(TodayAsksPresentation.meta(it).orEmpty()) }
    val isAccessibilitySize = LocalDynamicTypeSize.current.isAccessibilitySize
    val name = if (group == TodayAsksGroup.asks) localizedString("daily.morning.toDo") else null
    BoxWithConstraints(
        modifier.fillMaxWidth().testTag(group.identifier).then(if (name != null) Modifier.semantics { contentDescription = name } else Modifier),
    ) {
        val form = TodayAsksLayout.form(
            rowWidth = maxWidth - HLLayout.cardInset * 2,
            widestMeta = widestMeta,
            pairWidth = TodayAsksLayout.buttonsWidth(asks, buttonWidth),
            isAccessibilitySize = isAccessibilitySize,
        )
        HLCard {
            Column(
                Modifier.animateContentSize(hlAnimation(swiftUISmooth(0.3, visibilityThreshold = IntSize(1, 1)))),
                verticalArrangement = Arrangement.spacedBy(TodayAsksLayout.rowSpacing(form)),
            ) {
                for ((id, ask) in TodayAsksPresentation.ids(asks).zip(asks)) {
                    key(id) { TodayAskRow(ask, form, isPending = ask.itemKey in pendingKeys) { onAction(ask, it) } }
                }
            }
        }
    }
}

@Composable
fun TodayAskRow(
    ask: DailyAsk,
    form: TodayAsksLayout.Form,
    modifier: Modifier = Modifier,
    isPending: Boolean = false,
    onAction: (DailyPriorityItem.Action) -> Unit,
) {
    val oneLine = form == TodayAsksLayout.Form.oneLine
    val later = TodayAskRoute.laterAction(of = ask)?.let { action ->
        HLSwipeAction(TodayAsksPresentation.label(action), TodayAsksPresentation.swipeSymbol(action)) { onAction(action) }
    }
    val labels = @Composable { place: Modifier ->
        Column(place, verticalArrangement = Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
            // The state is never cut; the title becomes a little smaller before it is.
            Text(
                ask.title, HLTextRole.rowTitle, Modifier.semantics { heading() },
                lineLimit = if (oneLine) 1 else null, minimumScaleFactor = if (oneLine) TodayAsksLayout.titleMinimumScale else 1f,
            )
            TodayAsksPresentation.meta(ask)?.let {
                Text(it, HLTextRole.rowSubtitle, Modifier.testTag("dashboard.asks.meta"), status = TodayAsksPresentation.metaStyle(ask), lineLimit = if (oneLine) 1 else null)
            }
        }
    }
    val buttons = @Composable { sharesWidth: Boolean ->
        val primary = ask.primaryAction
        if (primary != null) {
            HLCompactActionPair(
                primaryTitle = TodayAsksPresentation.label(primary, of = ask),
                secondaryTitle = ask.secondaryAction?.let { TodayAsksPresentation.label(it, of = ask) },
                onPrimary = { onAction(primary) },
                onSecondary = { ask.secondaryAction?.let(onAction) },
                sharesWidth = sharesWidth,
                isPending = isPending,
                // Every row has its own "Later": said with the row it belongs to.
                subject = ask.title,
            )
        }
    }
    HlSwipeActions(leading = later, trailing = later, isEnabled = !isPending) { swipe ->
        Box(
            modifier.then(swipe).fillMaxWidth().heightIn(min = HLRowMetrics.minHeight).testTag("dashboard.asks.row.${ask.kind}"),
            contentAlignment = Alignment.CenterStart,
        ) {
            when {
                oneLine -> Row(horizontalArrangement = Arrangement.spacedBy(HLAskRowBudget.pairGap), verticalAlignment = Alignment.CenterVertically) {
                    labels(Modifier.weight(1f))
                    buttons(false)
                }
                LocalDynamicTypeSize.current.isAccessibilitySize -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                    labels(Modifier.fillMaxWidth())
                    buttons(true)
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs), horizontalAlignment = Alignment.End) {
                    labels(Modifier.fillMaxWidth())
                    buttons(false)
                }
            }
        }
    }
}
// inlined: TodayAskMetaProbe: rememberTextWidth measures the states without drawing them
// inlined: TodayAskButtons: HLCompactActionPair is the one look of the pair
// inlined: TodayAsksGroupName, title, meta, labels, buttons, laterSwipe: inside the card and the row
// omitted: easeOut 0.2: under reduced motion the rows change at once, as everywhere in this app

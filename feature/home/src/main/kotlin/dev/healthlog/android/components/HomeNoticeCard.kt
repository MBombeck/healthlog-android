package dev.healthlog.android.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.HlSwipeToDismiss
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.screens.dashboard.TodayAsksCard
import dev.healthlog.android.screens.dashboard.TodayAsksGroup

/** A notice on the start page in the form of the asks: its title over its line, its buttons at the end. A pull puts away what may be put away. */
@Composable
fun HomeNoticeCard(
    ask: DailyAsk,
    modifier: Modifier = Modifier,
    isPending: Boolean = false,
    onSecondary: () -> Unit = {},
    onHide: (() -> Unit)? = null,
    onAction: () -> Unit = {},
) = HlSwipeToDismiss(
    isEnabled = ask.mayBePutAway && onHide != null,
    onDismiss = { onHide?.invoke() },
) { card ->
    TodayAsksCard(
        listOf(ask),
        onAction = { _, action -> if (action.intent == noticeSecondaryIntent) onSecondary() else onAction() },
        modifier = modifier.then(card),
        pendingKeys = if (isPending) setOf(ask.itemKey) else emptySet(),
        group = TodayAsksGroup.notice,
    )
}

const val noticeSecondaryIntent = "notice.secondary"
const val noticeTier = "notice"

/** One that goes only when what it says is settled. */
const val standingNoticeTier = "notice.stays"

val DailyAsk.mayBePutAway: Boolean
    get() = tier == noticeTier

/** Swift: `DailyAsk.notice(_:title:line:actionKey:secondaryKey:stays:)` */
fun notice(
    kind: String,
    title: String,
    line: String?,
    actionKey: String? = "daily.action.ok",
    secondaryKey: String? = null,
    stays: Boolean = false,
): DailyAsk = DailyAsk(
    kind = kind,
    tier = if (stays) standingNoticeTier else noticeTier,
    itemKey = kind,
    title = title,
    body = line,
    actions = listOfNotNull(
        actionKey?.let { DailyPriorityItem.Action(labelKey = it, intent = "notice.action", href = null) },
        secondaryKey?.let { DailyPriorityItem.Action(labelKey = it, intent = noticeSecondaryIntent, href = null) },
    ),
)

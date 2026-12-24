package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp

object HLAccessRow {
    val configuration: HLRowConfiguration
        get() = HLRowConfiguration(stacking = HLRowConfiguration.Stacking.always, limitsLines = false, keepsValueLine = false)

    /** Whether the access is ending: the store says so, or the answer to the question is still being carried out. */
    fun isEnding(isRevoking: Boolean, isRunning: Boolean): Boolean = isRevoking || isRunning
}

/**
 * One access the person can end: a sign-in, a passkey, a token, a connected
 * assistant, a share link. The row stands in an `HLCard(layout = rows)` and ends
 * in the red sign that ends it; the same action hangs on a pull to the left and
 * on the long-press menu, where a rename stands beside it. All of them ask
 * through one runner, so a row never asks twice at once. It stays until the
 * store has taken it away; while that runs, the sign gives way to a spinner.
 * Name, facts and state stand one under the other and wrap: who has access is
 * what the person came to read.
 *
 * @param revoke null for an access that has already ended; the row then only says so in its [status]
 * @param identifier names the red sign for the tests
 */
@Composable
fun HLAccessRow(
    title: String,
    identifier: String,
    revoke: HLDeleteAction?,
    modifier: Modifier = Modifier,
    detail: String? = null,
    status: HLRowStatus? = null,
    isRevoking: Boolean = false,
    edit: HLRowEdit? = null,
) {
    val runner = remember { HLDeleteRunner() }
    val isEnding = HLAccessRow.isEnding(isRevoking, runner.isRunning)
    HlSwipeActions(
        isEnabled = !isEnding,
        leading = edit?.let { HLSwipeAction(it.title, HLRowEdit.symbol, keepsRow = true, action = it.perform) },
        trailing = revoke?.let { HLSwipeAction(it.wordText, it.symbol, keepsRow = true) { runner.trigger(it) } },
    ) { actions ->
        Row(modifier, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
            HLRowLayout(title, actions.weight(1f), subtitle = detail, configuration = HLAccessRow.configuration, trailing = status?.let { { it.Badge() } })
            // The sign ends on the card's inner edge like every row value; the room of its hit area reaches past it.
            val sign = Modifier.reachingPast(HLSpace.md)
            when {
                isEnding -> Box(sign.size(HLHitTarget.minimum), Alignment.Center) { HLInlineProgress() }
                // The sign has no words: spoken, it says what it does and to which access.
                revoke != null -> HLDeleteButton(HLDeleteButton.Form.icon, revoke, sign.testTag(identifier).semantics { stateDescription = title }, rowRunner = runner)
            }
        }
    }
    HLDeleteConfirmation(runner)
}

/** `.padding(.trailing, -past)` */
private fun Modifier.reachingPast(past: Dp): Modifier = layout { measurable, constraints ->
    val sign = measurable.measure(constraints)
    layout((sign.width - past.roundToPx()).coerceAtLeast(0), sign.height) { sign.placeRelative(0, 0) }
}

object HLAccessList {
    enum class Phase { loading, empty, rows }

    /** Known rows stay visible through a reload. */
    fun phase(isEmpty: Boolean, isLoading: Boolean): Phase = when {
        !isEmpty -> Phase.rows
        isLoading -> Phase.loading
        else -> Phase.empty
    }
}

/** The accesses of one kind inside a card: rows, two placeholder rows while the first read runs, one quiet line when there is none. */
@Composable
fun <Item> HLAccessList(items: List<Item>, id: (Item) -> Any, isLoading: Boolean, empty: String, emptyIdentifier: String, row: @Composable (Item) -> Unit) =
    when (HLAccessList.phase(items.isEmpty(), isLoading)) {
        HLAccessList.Phase.rows -> for (item in items) key(id(item)) { row(item) }
        HLAccessList.Phase.loading -> HLBlockLoading(rows = 2)
        HLAccessList.Phase.empty -> Box(Modifier.heightIn(min = HLLayout.rowMinHeight).testTag(emptyIdentifier), Alignment.CenterStart) { HLEmptyNote(empty) }
    }

// inlined: HLHitTarget.minimum 1 of 2: one square for both

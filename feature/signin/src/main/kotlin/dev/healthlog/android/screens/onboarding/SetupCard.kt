package dev.healthlog.android.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLMotion
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.SetupStore

object SetupCard {
    fun doneCount(rows: List<SetupTaskPresentation>): Int = rows.count { it.isSettled }

    /** Open rows always, settled ones once unfolded. The server's order holds. */
    fun visibleRows(rows: List<SetupTaskPresentation>, showsDone: Boolean): List<SetupTaskPresentation> = if (showsDone) rows else rows.filterNot { it.isSettled }

    /** A value or a to-do is text in the foreground; a waiting row and a warning are a status word, the warning with its symbol. */
    fun showsValueAsText(tone: SetupTaskPresentation.Tone): Boolean = tone == SetupTaskPresentation.Tone.settled || tone == SetupTaskPresentation.Tone.due

    fun status(`for`: SetupTaskPresentation): HLRowStatus? = when (`for`.tone) {
        SetupTaskPresentation.Tone.settled, SetupTaskPresentation.Tone.due -> null
        SetupTaskPresentation.Tone.open -> HLRowStatus(`for`.value)
        SetupTaskPresentation.Tone.warning -> HLRowStatus(`for`.value, icon = "exclamationmark.triangle.fill", tone = HLBadge.Tone.warning)
    }

    /** The key of the text. */
    fun message(`for`: SetupStore.DismissFailure): String = when (`for`) {
        SetupStore.DismissFailure.demo -> "setup.card.hide.demo"
        SetupStore.DismissFailure.failed -> "setup.card.hide.failed"
    }
}

/**
 * "Finish setting up": the rows the setup left open, each leading to where it is
 * done (server 1.50.0). The server detects every row from its domain, so a row
 * completes however it was done. "Hide this card" holds on every device.
 */
@Composable
fun SetupCard(
    rows: List<SetupTaskPresentation>,
    modifier: Modifier = Modifier,
    isHiding: Boolean = false,
    hideFailure: SetupStore.DismissFailure? = null,
    onOpen: (SetupTaskPresentation) -> Unit,
    onHide: () -> Unit,
) {
    var showsDone by rememberSaveable { mutableStateOf(false) }
    val doneCount = SetupCard.doneCount(rows)
    Column(modifier.testTag("setup.card").fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterHorizontally) {
        HLCard(
            localizedString("setup.card.title"),
            layout = HLCardLayout.rows,
            trailing = { Text(localizedString("setup.card.progress %lld %lld", doneCount, rows.size), HLTextRole.note, Modifier.testTag("setup.card.progress")) },
        ) {
            val visible = SetupCard.visibleRows(rows, showsDone)
            // The card grows and shrinks as one, so no gap between two rows appears on its own.
            Column(Modifier.animateContentSize(hlAnimation(HLMotion.spring())), Arrangement.spacedBy(HLLayout.rowSpacing)) {
                for (row in rows) {
                    key(row.id) {
                        AnimatedVisibility(row in visible, enter = fadeIn(hlAnimation(HLMotion.spring())), exit = fadeOut(hlAnimation(HLMotion.spring()))) {
                            TaskRow(row, onOpen)
                        }
                    }
                }
            }
        }
        if (hideFailure != null) {
            Text(localizedString(SetupCard.message(hideFailure)), HLTextRole.note, Modifier.testTag("setup.card.hideFailure"), multilineTextAlignment = TextAlign.Center)
        }
        val links = @Composable { side: Modifier -> Links(doneCount, showsDone, isHiding, side, onToggle = { showsDone = !showsDone }, onHide = onHide) }
        ViewThatFits(
            forms = listOf(
                { Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.buttonGap)) { links(Modifier.weight(1f, fill = false)) } },
                { Column(Modifier.fillMaxWidth()) { links(Modifier) } },
            ),
        )
    }
}

@Composable
private fun TaskRow(row: SetupTaskPresentation, onOpen: (SetupTaskPresentation) -> Unit) = HLRowButton({ onOpen(row) }, Modifier.testTag("setup.card.task.${row.id}")) {
    HLRow(
        row.title,
        detail = row.detail,
        value = if (SetupCard.showsValueAsText(row.tone)) row.value else null,
        status = SetupCard.status(row),
        accessory = HLRowAccessory.Chevron,
        wraps = true,
        leading = { HLRowGlyph(row.symbol) },
    )
}

@Composable
private fun Links(doneCount: Int, showsDone: Boolean, isHiding: Boolean, side: Modifier, onToggle: () -> Unit, onHide: () -> Unit) {
    if (doneCount > 0) {
        Box(side) {
            HLLinkButton(
                if (showsDone) localizedString("setup.card.hideDone") else localizedString("setup.card.showDone %lld", doneCount),
                Modifier.testTag("setup.card.toggleDone"),
                isExpanded = showsDone,
                action = onToggle,
            )
        }
    }
    Box(side) { HLLinkButton(localizedString("setup.card.hide"), Modifier.testTag("setup.card.hide"), enabled = !isHiding, action = onHide) }
}

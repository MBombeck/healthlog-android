package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** The two ranks a section header has. */
enum class HLSectionRank {
    /** One of the large parts of a screen. */
    area,

    /** A group inside an area, and every header on a settings page. */
    group,
    ;

    /** In a detail column beside a list an area becomes a group. A group stays a group. */
    fun lowered(by: Int): HLSectionRank = if (by > 0) group else this

    val textRole: HLTextRole get() = if (this == area) HLTextRole.areaHeader else HLTextRole.groupHeader
}

/** How many ranks the section headers below step down. A list that shows its detail beside it sets 1 (`hlSectionRankOffset`). */
val LocalHlSectionRankOffset = compositionLocalOf { 0 }

/** The published measures of a section header. */
object HLSectionHeaderMetrics {
    /** Room between the content above and the header. */
    val before: Dp = HLLayout.sectionGapBefore

    /** Room between the header and the card under it. */
    val after: Dp = HLLayout.sectionGapAfter

    /** What the header adds above itself, given what its container already puts there. Never less than nothing. */
    fun topPadding(gap: HLContainerGap): Dp = max(0f, (before - gap.before).value).dp

    /** Negative only where a container has said that it puts more than 8 pt under each element. */
    fun bottomPadding(gap: HLContainerGap): Dp = after - gap.after
}

/**
 * The header above a card or a group of cards. It brings its own room, 24 above
 * and 8 below, and takes off what its container says it puts there already.
 * The trailing place takes one text link or one icon button; it does not
 * change the height of the header.
 */
@Composable
fun HLSectionHeader(title: String, modifier: Modifier = Modifier, rank: HLSectionRank = HLSectionRank.group, trailing: (@Composable () -> Unit)? = null) {
    val gap = LocalHlContainerGap.current
    val padded = modifier.fillMaxWidth().verticalPadding(HLSectionHeaderMetrics.topPadding(gap), HLSectionHeaderMetrics.bottomPadding(gap))
    val titleText = @Composable { Text(title, rank.lowered(LocalHlSectionRankOffset.current).textRole, Modifier.fillMaxWidth().semantics { heading() }) }
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        // Large type needs the full width for the title.
        Column(padded, verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            titleText()
            trailing?.invoke()
        }
        return
    }
    // The trailing control takes its width from the title and nothing from the height.
    Layout(
        content = {
            titleText()
            trailing?.invoke()
        },
        modifier = padded,
    ) { measurables, constraints ->
        val control = measurables.getOrNull(1)?.let { it.measure(Constraints(maxWidth = it.maxIntrinsicWidth(Constraints.Infinity))) }
        val taken = control?.let { it.width + HLSpace.sm.roundToPx() } ?: 0
        val room = if (constraints.hasBoundedWidth) max(0, constraints.maxWidth - taken) else measurables[0].maxIntrinsicWidth(Constraints.Infinity)
        val text = measurables[0].measure(Constraints(minWidth = room, maxWidth = room))
        val width = room + taken
        layout(width, text.height, mapOf(FirstBaseline to text[FirstBaseline])) {
            text.placeRelative(0, 0)
            control?.placeRelative(width - control.width, (text.height - control.height) / 2)
        }
    }
}

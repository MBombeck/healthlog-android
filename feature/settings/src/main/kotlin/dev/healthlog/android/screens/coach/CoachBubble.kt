package dev.healthlog.android.screens.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLInsightProse
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.opacity

object CoachBubble {
    /** The room that stays free on the other side. */
    val freeSide = HLSpace.xxl

    /** A cell with more words than fit into this breaks; it grows with the text. */
    internal val widestCell = 150.sp

    /** A short value at the trailing edge stays in one line with its unit, and the table moves sideways instead. */
    internal const val shortCell = 24
}

/**
 * One message of a conversation with the coach, the same in the live sheet and
 * in a past conversation. The person's words stand at the trailing edge on the
 * recessed surface, the coach's at the leading edge on its always dark one.
 *
 * A bubble is as wide as its words and always leaves room on the other side.
 *
 * @param isArriving the answer is still being written
 */
@Composable
fun CoachBubble(text: String, isUser: Boolean, modifier: Modifier = Modifier, isArriving: Boolean = false) = Box(
    modifier.fillMaxWidth().padding(start = if (isUser) CoachBubble.freeSide else 0.dp, end = if (isUser) 0.dp else CoachBubble.freeSide),
    if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
) {
    val parts = remember(text, isUser, isArriving) { if (isUser) listOf(CoachProse.Words(text)) else CoachProse.parts(text, isArriving) }
    Column(
        Modifier
            .background(if (isUser) HLSurface.tertiary else HLColor.surfaceCanonicalDracula, RoundedRectangle(HLRadius.md))
            .padding(horizontal = HLSpace.md, vertical = HLSpace.sm),
        Arrangement.spacedBy(HLSpace.sm),
    ) {
        for (part in parts) {
            when (part) {
                is CoachProse.Words -> Text(HLInsightProse.attributed(part.text), font = HLTextRole.fieldText.font, foregroundStyle = if (isUser) HLText.primary else HLColor.aiHeroInk)
                is CoachProse.Table -> CoachTable(part)
            }
        }
    }
}

/** As wide as its columns need. What does not fit into the bubble is reached sideways. */
@Composable
private fun CoachTable(table: CoachProse.Table) {
    val rows = listOf(table.header) + table.rows
    val columns = table.header.size
    Layout(
        content = {
            rows.forEachIndexed { row, cells ->
                cells.forEachIndexed { column, cell ->
                    val alignment = when (table.alignments[column]) {
                        CoachProse.Table.Alignment.leading -> TextAlign.Start
                        CoachProse.Table.Alignment.center -> TextAlign.Center
                        CoachProse.Table.Alignment.trailing -> TextAlign.End
                    }
                    val font = if (row == 0) HLTextRole.fieldText.font.weight(Font.Weight.semibold) else HLTextRole.fieldText.font.monospacedDigit()
                    Text(HLInsightProse.attributed(cell), font = font, foregroundStyle = HLColor.aiHeroInk, multilineTextAlignment = alignment)
                }
            }
            repeat(rows.size - 1) { Box(Modifier.height(1.dp).background(HLColor.aiHeroInk.opacity(0.25))) }
        },
        Modifier.horizontalScroll(rememberScrollState()),
    ) { measurables, _ ->
        val cells = measurables.take(rows.size * columns)
        val gap = HLSpace.md.roundToPx()
        val room = HLSpace.xs.roundToPx()
        val widest = CoachBubble.widestCell.roundToPx()
        val widths = List(columns) { column ->
            rows.indices.maxOf { row ->
                val whole = cells[row * columns + column].maxIntrinsicWidth(Constraints.Infinity)
                val staysWhole = table.alignments[column] == CoachProse.Table.Alignment.trailing && rows[row][column].length <= CoachBubble.shortCell
                if (staysWhole) whole else minOf(whole, widest)
            }
        }
        val placed = cells.mapIndexed { index, cell -> cell.measure(Constraints.fixedWidth(widths[index % columns])) }
        val heights = rows.indices.map { row -> placed.subList(row * columns, (row + 1) * columns).maxOf { it.height } + 2 * room }
        val width = widths.sum() + gap * (columns - 1)
        val lines = measurables.drop(cells.size).map { it.measure(Constraints.fixedWidth(width)) }
        layout(width, heights.sum()) {
            var y = 0
            for (row in rows.indices) {
                var x = 0
                for (column in 0 until columns) {
                    placed[row * columns + column].placeRelative(x, y + room)
                    x += widths[column] + gap
                }
                y += heights[row]
                lines.getOrNull(row)?.placeRelative(0, y)
            }
        }
    }
}

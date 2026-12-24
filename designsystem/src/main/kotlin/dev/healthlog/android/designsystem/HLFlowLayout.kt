package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min

/**
 * Lays its children out like words in a paragraph. A child wider than the
 * whole line gets the line's width and no more, so a long chip shortens its
 * text instead of running out of the card. [lineSpacing] is the same as
 * [spacing] unless the children are words of one text.
 */
@Composable
fun HLFlowLayout(modifier: Modifier = Modifier, spacing: Dp = HLSpace.sm, lineSpacing: Dp = spacing, content: @Composable () -> Unit) =
    Layout(content, modifier, FlowPolicy(spacing, lineSpacing))

object HLFlowLayout {
    /** Where each child stands, from the top leading corner. Children of unequal height are centred on their line. */
    fun frames(sizes: List<IntSize>, width: Int, spacing: Int, lineSpacing: Int = spacing): List<IntRect> {
        val frames = mutableListOf<IntRect>()
        var lineStart = 0
        var x = 0
        var y = 0
        var lineHeight = 0

        fun closeLine() {
            for (index in lineStart until frames.size) {
                val frame = frames[index]
                frames[index] = frame.translate(0, (lineHeight - frame.height) / 2)
            }
            lineStart = frames.size
        }

        for (size in sizes) {
            val itemWidth = min(size.width, width)
            if (x > 0 && x + itemWidth > width) {
                closeLine()
                x = 0
                y += lineHeight + lineSpacing
                lineHeight = 0
            }
            frames += IntRect(x, y, x + itemWidth, y + size.height)
            x += itemWidth + spacing
            lineHeight = max(lineHeight, size.height)
        }
        closeLine()
        return frames
    }
}

private data class FlowPolicy(private val spacing: Dp, private val lineSpacing: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val children = measurables.map { it.measure(Constraints(maxWidth = constraints.maxWidth)) }
        val frames = HLFlowLayout.frames(children.map { IntSize(it.width, it.height) }, constraints.maxWidth, spacing.roundToPx(), lineSpacing.roundToPx())
        val width = (frames.maxOfOrNull { it.right } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        return layout(width, max(constraints.minHeight, frames.maxOfOrNull { it.bottom } ?: 0)) {
            children.forEachIndexed { index, child -> child.placeRelative(frames[index].left, frames[index].top) }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.sumOf { it.maxIntrinsicWidth(height) } + spacing.roundToPx() * max(0, measurables.size - 1)

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val sizes = measurables.map { child -> min(child.maxIntrinsicWidth(Constraints.Infinity), width).let { IntSize(it, child.minIntrinsicHeight(it)) } }
        return HLFlowLayout.frames(sizes, width, spacing.roundToPx(), lineSpacing.roundToPx()).maxOfOrNull { it.bottom } ?: 0
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)
}

// inlined: HLSpace.sm 1 of 2: one function here, a type and a helper there

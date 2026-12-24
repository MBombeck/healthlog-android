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

/**
 * A row of equal tile actions that stacks when a label would break. It asks
 * whether the widest label fits its equal share, not whether all of them fit
 * side by side by their sum.
 */
@Composable
internal fun HLTileActionRow(
    modifier: Modifier = Modifier,
    spacing: Dp = HLSpace.sm,
    /** The widest one action grows; null shares the whole width. */
    maximumItemWidth: Dp? = null,
    content: @Composable () -> Unit,
) = Layout(content, modifier, TileActionRowPolicy(spacing, maximumItemWidth))

internal object HLTileActionRow {
    enum class Arrangement { row, column }

    /** [idealWidths] are the one-line widths; without a width to fill it is always the row. */
    fun arrangement(idealWidths: List<Int>, spacing: Int, available: Int?): Arrangement {
        if (available == null || idealWidths.size <= 1) return Arrangement.row
        val share = (available - spacing * (idealWidths.size - 1)) / idealWidths.size
        return if (idealWidths.max() <= share) Arrangement.row else Arrangement.column
    }

    /** The part of [available] the row takes, from the leading edge: all of it, or as much as the actions fill at their widest. */
    fun rowWidth(available: Int, count: Int, spacing: Int, maximumItemWidth: Int?): Int =
        if (maximumItemWidth == null || count <= 0) available else minOf(available, count * maximumItemWidth + (count - 1) * spacing)

    /** The width of one action where they stand stacked. */
    fun columnWidth(available: Int, maximumItemWidth: Int?): Int = minOf(available, maximumItemWidth ?: available)
}

private data class TileActionRowPolicy(private val spacing: Dp, private val maximumItemWidth: Dp?) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        if (measurables.isEmpty()) return layout(0, 0) {}
        val gap = spacing.roundToPx()
        val ideals = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else ideals.max() * measurables.size + gap * (measurables.size - 1)
        val widest = maximumItemWidth?.roundToPx()
        val used = HLTileActionRow.rowWidth(width, measurables.size, gap, widest)
        return when (HLTileActionRow.arrangement(ideals, gap, used)) {
            HLTileActionRow.Arrangement.row -> {
                val share = (used - gap * (measurables.size - 1)) / measurables.size
                val height = measurables.maxOf { it.minIntrinsicHeight(share) }
                val buttons = measurables.map { it.measure(Constraints(minWidth = share, maxWidth = share, minHeight = height)) }
                layout(width, buttons.maxOf { it.height }) {
                    buttons.forEachIndexed { index, button -> button.placeRelative(index * (share + gap), 0) }
                }
            }
            HLTileActionRow.Arrangement.column -> {
                val buttons = measurables.map { it.measure(Constraints.fixedWidth(HLTileActionRow.columnWidth(width, widest))) }
                layout(width, buttons.sumOf { it.height } + gap * (buttons.size - 1)) {
                    var y = 0
                    for (button in buttons) {
                        button.placeRelative(0, y)
                        y += button.height + gap
                    }
                }
            }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        if (measurables.isEmpty()) 0 else measurables.maxOf { it.maxIntrinsicWidth(height) } * measurables.size + spacing.roundToPx() * (measurables.size - 1)
}

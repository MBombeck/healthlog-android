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
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The rules of the grid, without a view. */
object HLAdaptiveGrid {
    /** `min(maximum, floor(width / minimum))`, never under one. With [even] an odd count above one drops by one. */
    fun columns(width: Dp, minimum: Dp, maximum: Int, spacing: Dp = 0.dp, even: Boolean = false): Int {
        if (maximum <= 1 || minimum <= 0.dp || !width.value.isFinite() || width <= 0.dp) return 1
        val fitting = floor((width + spacing) / (minimum + spacing)).toInt()
        val count = max(1, min(maximum, fitting))
        return if (even && count > 1 && count % 2 != 0) count - 1 else count
    }

    /** The most columns at a text size: two from the first accessibility size on, one from AX3 on. */
    fun maximumColumns(maximum: Int, at: DynamicTypeSize): Int = when {
        at >= DynamicTypeSize.accessibility3 -> min(maximum, 1)
        at.isAccessibilitySize -> min(maximum, 2)
        else -> maximum
    }

    /** The width of one tile, capped at [HLLayout.tileMaxWidth]. */
    fun tileWidth(width: Dp, columns: Int, spacing: Dp = HLLayout.tileGap): Dp {
        val count = max(1, columns)
        val even = (width - spacing * (count - 1)) / count
        return even.coerceIn(0.dp, HLLayout.tileMaxWidth)
    }

    /** How wide the row of [columns] tiles stands at [width]. */
    fun rowWidth(width: Dp, columns: Int, spacing: Dp = HLLayout.tileGap): Dp {
        val count = max(1, columns)
        return tileWidth(width, columns, spacing) * count + spacing * (count - 1)
    }
}

// omitted: Cache, rowHeights, makeCache, updateCache, sizeThatFits, placeSubviews: Compose measures once and keeps the result itself

/**
 * A grid of tiles whose column count comes from the width it is given. A tile
 * never grows over [HLLayout.tileMaxWidth]; where the columns would be wider,
 * the row stands centred. Every tile of a row takes the height of the tallest.
 */
@Composable
fun HLAdaptiveGrid(
    minimumTileWidth: Dp,
    maximumColumns: Int,
    modifier: Modifier = Modifier,
    evenColumns: Boolean = false,
    spacing: Dp = HLLayout.tileGap,
    content: @Composable () -> Unit,
) = Layout(content, modifier, AdaptiveGridPolicy(minimumTileWidth, maximumColumns, evenColumns, spacing))

private data class AdaptiveGridPolicy(
    private val minimumTileWidth: Dp,
    private val maximumColumns: Int,
    private val evenColumns: Boolean,
    private val spacing: Dp,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else idealWidth.roundToPx()
        val columns = HLAdaptiveGrid.columns(width.toDp(), minimumTileWidth, maximumColumns, spacing, evenColumns)
        val gap = spacing.roundToPx()
        val tile = min(HLLayout.tileMaxWidth.roundToPx(), max(0, width - gap * (columns - 1)) / columns)
        val start = max(0, (width - tile * columns - gap * (columns - 1)) / 2)
        val rows = measurables.chunked(columns).map { row ->
            val height = row.maxOf { it.minIntrinsicHeight(tile) }
            row.map { it.measure(Constraints(minWidth = tile, maxWidth = tile, minHeight = height, maxHeight = Constraints.Infinity)) }
        }
        val heights = rows.map { row -> row.maxOf { it.height } }
        return layout(width, heights.sum() + gap * max(0, rows.size - 1)) {
            var y = 0
            rows.forEachIndexed { index, row ->
                row.forEachIndexed { column, child -> child.placeRelative(start + column * (tile + gap), y) }
                y += heights[index] + gap
            }
        }
    }

    /** Without a width the grid asks for the maximum columns of minimum tiles. */
    private val idealWidth: Dp get() = minimumTileWidth * max(1, maximumColumns) + spacing * (max(1, maximumColumns) - 1)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = idealWidth.roundToPx()
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = minimumTileWidth.roundToPx()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val columns = HLAdaptiveGrid.columns(width.toDp(), minimumTileWidth, maximumColumns, spacing, evenColumns)
        val gap = spacing.roundToPx()
        val tile = min(HLLayout.tileMaxWidth.roundToPx(), max(0, width - gap * (columns - 1)) / columns)
        val rows = measurables.chunked(columns)
        return rows.sumOf { row -> row.maxOf { it.minIntrinsicHeight(tile) } } + gap * max(0, rows.size - 1)
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)
}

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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** What a tile in a grid is. Each role has one minimum width and one most columns, on every screen. */
enum class HLTileRole {
    /** A metric tile in its narrow row form (value, sparkline): the server's rule for the start page's one row. */
    metric,

    /** A score ring with its value and name. */
    ring,

    /** A card of text: a medication, a correlation, a vital value. */
    text,

    /** A card with a chart and its axis. */
    history,
    ;

    /** The narrowest a tile of the role gets. */
    val minimumWidth: Dp
        get() = when (this) {
            metric -> 176.dp
            ring -> 128.dp
            text, history -> HLLayout.module
        }

    /** The most tiles of the role in one row. */
    val maximumColumns: Int
        get() = when (this) {
            metric -> 6
            ring -> 5
            text, history -> 3
        }

    /** The widest a tile of the role grows; null where the row fills its width, so its edges line up with the cards above and below it. */
    val maximumTileWidth: Dp?
        get() = when (this) {
            ring -> HLLayout.tileMaxWidth
            metric, text, history -> null
        }
}

/** The rules of the grid, without a view. */
object HLAdaptiveGrid {
    /** The smallest a ring tile (ring, value, name) may get: the phone's two columns down to a 320 dp window. */
    val ringTileMinimumWidth: Dp = HLTileRole.ring.minimumWidth

    /** From this width on an odd count may stand in one row although the grid asks for even columns, so no fold runs through the middle tile. */
    val oddRowMinimumWidth: Dp = 700.dp

    /** `min(maximum, floor(width / minimum))`, never under one. With [even] an odd count above one drops by one. */
    fun columns(width: Dp, minimum: Dp, maximum: Int, spacing: Dp = 0.dp, even: Boolean = false): Int {
        if (maximum <= 1 || minimum <= 0.dp || !width.value.isFinite() || width <= 0.dp) return 1
        val fitting = floor((width + spacing) / (minimum + spacing)).toInt()
        val count = max(1, min(maximum, fitting))
        return if (even && count > 1 && count % 2 != 0) count - 1 else count
    }

    /**
     * The columns for [count] tiles, the grid's whole rule. [sharesRow]: fewer
     * tiles than columns take the row between them. [avoidsLoneTile]: a tile
     * alone in the last row moves into one row where all fit; a lone tile or a
     * last row two places short takes one column fewer where that leaves fewer
     * empty places and none alone.
     */
    fun columns(
        width: Dp,
        count: Int,
        minimum: Dp,
        maximum: Int,
        spacing: Dp = HLLayout.tileGap,
        even: Boolean = false,
        sharesRow: Boolean = false,
        avoidsLoneTile: Boolean = false,
    ): Int {
        val base = columns(width, minimum, maximum, spacing, even)
        return when {
            count <= 0 || base <= 1 -> base
            sharesRow && count < base -> count
            !avoidsLoneTile -> base
            else -> closingColumns(base, count, fitting = columns(width, minimum, maximum, spacing), oddAllowed = !even || width >= oddRowMinimumWidth)
        }
    }

    /** The columns that close the last row of [count] tiles in [base] columns. `oddAllowed = false` never lands on an odd count above one. */
    fun closingColumns(base: Int, count: Int, fitting: Int, oddAllowed: Boolean = true): Int {
        if (base <= 1 || !leavesGap(count, base)) return base
        if (leavesLoneTile(count, base) && count <= fitting && (count % 2 == 0 || oddAllowed)) return count
        val fewer = base - 1
        val closes = fewer >= 2 && (fewer % 2 == 0 || oddAllowed) && !leavesLoneTile(count, fewer) && emptyPlaces(count, fewer) < emptyPlaces(count, base)
        return if (closes) fewer else base
    }

    /** Whether one tile stands alone in the last row. */
    fun leavesLoneTile(itemCount: Int, columns: Int): Boolean = columns > 1 && itemCount > columns && itemCount % columns == 1

    /** The empty places of the last row: none where the tiles fill every row or stand in one row. */
    fun emptyPlaces(itemCount: Int, columns: Int): Int = if (columns <= 1 || itemCount <= columns) 0 else (columns - itemCount % columns) % columns

    /** Whether the grid tries one column fewer: a tile alone, or two places or more left empty. A single empty place stays. */
    fun leavesGap(itemCount: Int, columns: Int): Boolean = leavesLoneTile(itemCount, columns) || emptyPlaces(itemCount, columns) >= 2

    /** The most columns at a text size: two from the first accessibility size on, one from AX3 on. */
    fun maximumColumns(maximum: Int, at: DynamicTypeSize): Int = when {
        at >= DynamicTypeSize.accessibility3 -> min(maximum, 1)
        at.isAccessibilitySize -> min(maximum, 2)
        else -> maximum
    }

    /** The width of one tile: the whole width in one column, the even share of the row otherwise, capped at [maximum] where a cap is set. */
    fun tileWidth(width: Dp, columns: Int, spacing: Dp = HLLayout.tileGap, maximum: Dp? = HLLayout.tileMaxWidth): Dp {
        if (columns <= 1) return width.coerceAtLeast(0.dp)
        val share = (width - spacing * (columns - 1)) / columns
        return minOf(maximum ?: share, share).coerceAtLeast(0.dp)
    }

    /** How wide the row of [columns] tiles stands at [width]. */
    fun rowWidth(width: Dp, columns: Int, spacing: Dp = HLLayout.tileGap, maximum: Dp? = HLLayout.tileMaxWidth): Dp {
        val count = max(1, columns)
        return tileWidth(width, columns, spacing, maximum) * count + spacing * (count - 1)
    }
}

// omitted: Cache, rowHeights, makeCache, updateCache, sizeThatFits, placeSubviews: Compose measures once and keeps the result itself

/**
 * The one grid of tiles. Its column count comes from the width it is given and
 * the count of its tiles ([HLAdaptiveGrid.columns]). A tile never grows over
 * [maximumTileWidth]; where the columns would be wider, the row stands centred.
 * Without a cap the row fills its width. A single column fills it as every card
 * beside it does. Every tile of a row takes the height of the tallest.
 */
@Composable
fun HLAdaptiveGrid(
    minimumTileWidth: Dp,
    maximumColumns: Int,
    modifier: Modifier = Modifier,
    evenColumns: Boolean = false,
    maximumTileWidth: Dp? = HLLayout.tileMaxWidth,
    spacing: Dp = HLLayout.tileGap,
    avoidsLoneTile: Boolean = false,
    content: @Composable () -> Unit,
) = Layout(content, modifier, AdaptiveGridPolicy(minimumTileWidth, maximumColumns, evenColumns, maximumTileWidth, spacing, avoidsLoneTile, keepsColumns = false))

/** The grid of a role: its minimum, its most columns (fewer at the accessibility sizes) and its cap, the last row closed where one column fewer closes it. */
@Composable
fun HLAdaptiveGrid(
    role: HLTileRole,
    modifier: Modifier = Modifier,
    dynamicTypeSize: DynamicTypeSize = LocalDynamicTypeSize.current,
    maximumColumns: Int? = null,
    evenColumns: Boolean = false,
    spacing: Dp = HLLayout.tileGap,
    content: @Composable () -> Unit,
) = HLAdaptiveGrid(
    role.minimumWidth, HLAdaptiveGrid.maximumColumns(maximumColumns ?: role.maximumColumns, dynamicTypeSize), modifier,
    evenColumns, role.maximumTileWidth, spacing, avoidsLoneTile = true, content,
)

/**
 * `LazyVGrid(columns: [GridItem(.adaptive(minimum:))])`: as many columns as fit,
 * all equally wide. A short row stands at the leading edge in its columns, so
 * the tiles of one group stand under those of the group above. Not lazy.
 */
@Composable
fun LazyVGrid(minimum: Dp, modifier: Modifier = Modifier, spacing: Dp = HLSpace.sm, content: @Composable () -> Unit) =
    Layout(content, modifier, AdaptiveGridPolicy(minimum, Int.MAX_VALUE, evenColumns = false, maximumTileWidth = null, spacing, avoidsLoneTile = false, keepsColumns = true))

private data class AdaptiveGridPolicy(
    private val minimumTileWidth: Dp,
    private val maximumColumns: Int,
    private val evenColumns: Boolean,
    private val maximumTileWidth: Dp?,
    private val spacing: Dp,
    private val avoidsLoneTile: Boolean,
    /** A short row keeps the columns of a full one. */
    private val keepsColumns: Boolean,
) : MeasurePolicy {
    private fun Density.columns(width: Int, itemCount: Int): Int = HLAdaptiveGrid.columns(
        width.toDp(), itemCount, minimumTileWidth, maximumColumns, spacing, evenColumns, sharesRow = maximumTileWidth == null && !keepsColumns, avoidsLoneTile = avoidsLoneTile,
    )

    private fun Density.tile(width: Int, columns: Int): Int = floor(HLAdaptiveGrid.tileWidth(width.toDp(), columns, spacing, maximumTileWidth).toPx() + 0.01f).toInt()

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else idealWidth.roundToPx()
        val columns = columns(width, measurables.size)
        val gap = spacing.roundToPx()
        val tile = tile(width, columns)
        // A capped row stands centred, a short single row at the width of the tiles it holds.
        val used = if (keepsColumns) columns else min(columns, max(1, measurables.size))
        val start = if (keepsColumns) 0 else max(0, (width - tile * used - gap * (used - 1)) / 2)
        val rows = measurables.chunked(columns).map { row ->
            // One column: the tile's own height; a row: the tallest one's.
            val height = if (columns > 1) row.maxOf { it.minIntrinsicHeight(tile) } else 0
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
    private val idealWidth: Dp get() = if (keepsColumns) minimumTileWidth else minimumTileWidth * max(1, maximumColumns) + spacing * (max(1, maximumColumns) - 1)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = idealWidth.roundToPx()
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = minimumTileWidth.roundToPx()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val columns = columns(width, measurables.size)
        val tile = tile(width, columns)
        val rows = measurables.chunked(columns)
        return rows.sumOf { row -> row.maxOf { it.minIntrinsicHeight(tile) } } + spacing.roundToPx() * max(0, rows.size - 1)
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)
}

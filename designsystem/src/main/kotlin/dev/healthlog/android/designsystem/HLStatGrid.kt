package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** One key figure of a statistic: a label over a value, the unit under it. An empty unit draws no line. */
data class HLStatCell(
    val label: String,
    val value: String,
    val unit: String? = null,
    /** One quiet line under the figure, for what belongs to it alone (the usual range under the usual value). */
    val note: String? = null,
) {
    val id: String get() = label

    companion object {
        /** A cell for a number with its unit, written as [HLValueText] writes it. A length of time comes as finished text in [value]. */
        operator fun invoke(label: String, value: Double, unit: HLUnit, fractionDigits: IntRange? = null, note: String? = null, locale: Locale = Locale.getDefault()): HLStatCell {
            val parts = HLValueFormat.parts(value, unit, fractionDigits, locale)
            return HLStatCell(label, parts.number, (parts.leading + parts.trailing).trim(), note)
        }
    }
}

object HLStatGrid {
    /** One row of cells under an optional heading. */
    data class Section(val cells: List<HLStatCell>, val title: String? = null) {
        val id: String get() = title.orEmpty() + cells.joinToString("|") { it.label }
    }

    /** From the accessibility sizes on the cells stand two by two. */
    fun stacks(size: DynamicTypeSize): Boolean = size.isAccessibilitySize

    /**
     * Cells per row at a measured [width]; unmeasured all of them, two from the
     * accessibility sizes on. Cells that carry a word ([minimum] from
     * [HLLayout.statCellWideMinWidth] on) need more room there, and from AX3 on
     * the row to themselves.
     */
    fun columns(count: Int, at: DynamicTypeSize, width: Dp? = null, minimum: Dp = HLLayout.statCellMinWidth): Int {
        val holdsWords = minimum >= HLLayout.statCellWideMinWidth
        val maximum = if (holdsWords) HLAdaptiveGrid.maximumColumns(max(1, count), at) else max(1, if (stacks(at)) min(2, count) else count)
        if (width == null) return maximum
        return HLAdaptiveGrid.columns(
            width, count,
            minimum = if (holdsWords && stacks(at)) maxOf(minimum, HLLayout.statCellWideLargeTypeMinWidth) else minimum,
            maximum = maximum, spacing = HLLayout.statCellGap, avoidsLoneTile = true,
        )
    }

    /** The cells cut into rows of [columns]. */
    fun rows(cells: List<HLStatCell>, columns: Int): List<List<HLStatCell>> = if (columns > 0) cells.chunked(columns) else emptyList()

    /** The first heading hears the page's gap above it, a later one follows a row of cells directly. */
    fun headingGap(isFirst: Boolean, page: HLContainerGap): HLContainerGap = HLContainerGap(before = if (isFirst) page.before else 0.dp, after = 0.dp)
}

/**
 * The statistic raster of every detail page: Min, Ø, Max, Median, each in a
 * recessed cell, side by side. A page with two series stacks one row per
 * series, each under a small heading. The cells of a row share one height.
 */
@Composable
fun HLStatGrid(sections: List<HLStatGrid.Section>, modifier: Modifier = Modifier) = StatGrid(sections, HLLayout.statCellMinWidth, modifier)

@Composable
private fun StatGrid(sections: List<HLStatGrid.Section>, minimumCellWidth: Dp, modifier: Modifier) {
    val containerGap = LocalHlContainerGap.current
    val typeSize = LocalDynamicTypeSize.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth
        Column {
            sections.filter { it.cells.isNotEmpty() }.forEachIndexed { index, section ->
                key(section.id) {
                    if (!section.title.isNullOrEmpty()) {
                        CompositionLocalProvider(LocalHlContainerGap provides HLStatGrid.headingGap(index == 0, containerGap)) {
                            HLSectionHeader(section.title, rank = HLSectionRank.group)
                        }
                    } else if (index > 0) {
                        Box(Modifier.height(HLLayout.statCellGap))
                    }
                    val columns = HLStatGrid.columns(section.cells.size, typeSize, width, minimumCellWidth)
                    StatRows(HLStatGrid.rows(section.cells, columns), columns)
                }
            }
        }
    }
}

/** One row, optionally under a heading. Cells with a word or a length of time take [HLLayout.statCellWideMinWidth] as [minimumCellWidth]. */
@Composable
fun HLStatGrid(cells: List<HLStatCell>, modifier: Modifier = Modifier, title: String? = null, minimumCellWidth: Dp = HLLayout.statCellMinWidth) =
    StatGrid(listOf(HLStatGrid.Section(cells, title)), minimumCellWidth, modifier)

/** Every cell of a row takes the height of the tallest. */
@Composable
private fun StatRows(rows: List<List<HLStatCell>>, columns: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.statCellGap)) {
        for (row in rows) {
            HLEqualWidthRow(HLLayout.statCellGap) {
                for (cell in row) key(cell.id) { HLStatTile(cell) }
                // A short last row keeps the width of the full ones.
                repeat(columns - row.size) { Box(Modifier) }
            }
        }
    }
}

object HLStatTile {
    /** Most lines a label takes; a word that does not fit moves down whole. */
    const val labelLineLimit = 2

    /** From the accessibility sizes on, more than any label has. */
    const val labelLineLimitAtTheLargest = 6

    /** Lines a value takes: one, or one per part of a length of time written over two lines. */
    fun valueLineLimit(value: String): Int = value.split("\n").size

    /** What is read aloud: label, value, unit, note. */
    fun spokenText(cell: HLStatCell): String = listOfNotNull(cell.label, cell.value, cell.unit, cell.note).filter { it.isNotEmpty() }.joinToString(" ")
}

/** One cell of [HLStatGrid] on the recessed surface. Up to the accessibility sizes a value shrinks rather than wraps, from there on it wraps. */
@Composable
fun HLStatTile(cell: HLStatCell, modifier: Modifier = Modifier) {
    val wraps = LocalDynamicTypeSize.current.isAccessibilitySize
    val scale = if (wraps) 1f else 0.7f
    Column(
        modifier
            .fillMaxWidth()
            .background(HLSurface.tertiary, RoundedRectangle(HLRadius.sm))
            .padding(vertical = HLSpace.sm)
            .clearAndSetSemantics { contentDescription = HLStatTile.spokenText(cell) },
        verticalArrangement = Arrangement.spacedBy(HLSpace.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Two cells to a row are narrow for the largest sizes, and a word as long as the cell shrinks there as well.
        Text(
            cell.label, HLTextRole.tileLabel, lineLimit = if (wraps) HLStatTile.labelLineLimitAtTheLargest else HLStatTile.labelLineLimit,
            minimumScaleFactor = 0.7f, multilineTextAlignment = TextAlign.Center,
        )
        HlNumericChange(cell.value) {
            Text(it, HLTextRole.compactValue, lineLimit = if (wraps) null else HLStatTile.valueLineLimit(it), minimumScaleFactor = scale, multilineTextAlignment = TextAlign.Center)
        }
        if (!cell.unit.isNullOrEmpty()) {
            Text(cell.unit, HLTextRole.compactUnit, lineLimit = if (wraps) null else 1, minimumScaleFactor = scale, multilineTextAlignment = TextAlign.Center)
        }
        if (!cell.note.isNullOrEmpty()) {
            Text(cell.note, HLTextRole.compactUnit, lineLimit = if (wraps) null else HLStatTile.labelLineLimit, minimumScaleFactor = scale, multilineTextAlignment = TextAlign.Center)
        }
    }
}

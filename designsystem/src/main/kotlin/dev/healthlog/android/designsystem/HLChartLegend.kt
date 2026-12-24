package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HLChartLegend {
    /** What the key of an entry shows: the mark as the chart draws it. */
    sealed interface Mark {
        data class Line(val color: Color) : Mark
        data class Dashed(val color: Color) : Mark
        data class Area(val color: Color) : Mark
        data class Point(val color: Color) : Mark

        /** The surface's own mark (a calendar's drop), in the key's square and drawn by the code that draws it there. */
        class Custom(val mark: @Composable () -> Unit) : Mark
    }

    /** @param value the amount this entry stands for, shown at the row's end in [Arrangement.Rows] only (the minutes of a sleep stage) */
    class Item(val mark: Mark, val label: String, val value: String? = null)

    /** How the entries stand. */
    sealed interface Arrangement {
        /** Side by side, wrapping. */
        data object Flow : Arrangement

        /** In columns of one width, for a legend of many entries whose pairs are read together (the cycle calendar). */
        data class Columns(val count: Int) : Arrangement

        /** One row each with its value at the end, in the roles of a fact row. */
        data object Rows : Arrangement
    }

    /** The text of an entry, in every arrangement but [Arrangement.Rows]. */
    val labelRole = HLTextRole.chartAxis
}

/**
 * The one legend of the app's charts and marked grids. Every entry is a key and
 * a name; the entries flow like words and wrap onto the next line, so a long
 * name in another language never cuts the others. It is read as one element.
 */
@Composable
fun HLChartLegend(items: List<HLChartLegend.Item>, modifier: Modifier = Modifier, arrangement: HLChartLegend.Arrangement = HLChartLegend.Arrangement.Flow) {
    when (arrangement) {
        HLChartLegend.Arrangement.Flow -> HLFlowLayout(modifier.semantics(mergeDescendants = true) {}, spacing = HLSpace.md, lineSpacing = HLSpace.xs) {
            for (item in items) Entry(item)
        }
        is HLChartLegend.Arrangement.Columns -> Column(modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm)) {
            for (row in items.chunked(arrangement.count)) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    for (item in row) Box(Modifier.weight(1f)) { Entry(item) }
                    repeat(arrangement.count - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        HLChartLegend.Arrangement.Rows -> Column(modifier, Arrangement.spacedBy(HLSpace.sm)) { for (item in items) LegendRow(item) }
    }
}

@Composable
private fun Entry(item: HLChartLegend.Item) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
    HLChartLegendKey(item.mark)
    Text(item.label, HLChartLegend.labelRole)
}

@Composable
private fun LegendRow(item: HLChartLegend.Item) =
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        HLChartLegendKey(item.mark)
        Text(item.label, HLFactRow.labelRole, Modifier.weight(1f))
        if (item.value != null) Text(item.value, HLFactRow.valueRole, multilineTextAlignment = TextAlign.End)
    }

object HLChartLegendKey {
    /** The square every key stands in, at the text size "Large". */
    val baseSide: Dp = 16.dp

    /** A point's share of the square. */
    const val pointShare = 0.5f
}

/** The key of one legend entry: the mark in a square that grows with the text beside it. The name carries the entry. */
@Composable
fun HLChartLegendKey(mark: HLChartLegend.Mark, modifier: Modifier = Modifier) {
    val side = scaledMetric(HLChartLegendKey.baseSide, relativeTo = Font.TextStyle.caption)
    Box(modifier.size(side).clearAndSetSemantics {}, Alignment.Center) {
        when (mark) {
            is HLChartLegend.Mark.Line -> Box(Modifier.fillMaxWidth().height(HLChartStyle.lineWidth).background(mark.color, Capsule))
            is HLChartLegend.Mark.Dashed -> Box(
                Modifier.fillMaxSize().drawBehind {
                    val dashes = PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray())
                    drawLine(mark.color, Offset(0f, center.y), Offset(size.width, center.y), HLChartGrid.thresholdWidth.toPx(), pathEffect = dashes)
                },
            )
            is HLChartLegend.Mark.Area -> Box(Modifier.fillMaxSize().background(mark.color, RoundedRectangle(HLRadius.xs)))
            is HLChartLegend.Mark.Point -> Box(Modifier.size(side * HLChartLegendKey.pointShare).background(mark.color, Circle))
            is HLChartLegend.Mark.Custom -> mark.mark()
        }
    }
}

/** The legend of a scale: the word of its low end, the steps as points from low to high, the word of its high end. */
@Composable
fun HLChartScaleLegend(low: String, high: String, colors: List<Color>, modifier: Modifier = Modifier) =
    Row(modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        Text(low, HLChartLegend.labelRole)
        Row { for (color in colors) HLChartLegendKey(HLChartLegend.Mark.Point(color)) }
        Text(high, HLChartLegend.labelRole)
    }

// omitted: drawn: Mark.Custom takes the composable itself
// inlined: HLLegendLine, path, shape: HLChartLegendKey

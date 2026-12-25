package dev.healthlog.android.screens.timeline

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.textLineHeight
import kotlin.math.floor

/**
 * How the rows of the full chart share its height. Every lane and every line
 * stands at once, without scrolling: the bars keep a fixed measure, the lines
 * share what is left. The more rows, the lower they get, in three steps: roomy as
 * on the page, then tight bars, then name and number on one line. Only when even
 * that does not fit do they keep a readable measure and the chart scrolls.
 */
data class TimelineFullChartLayout(
    val density: TimelineDensity,
    /** The rows do not fit at their smallest. */
    val scrolls: Boolean,
) {
    /** The line heights of the names at a text size. */
    data class TextLines(
        /** The name of a lane or a line, `rowTitle`. */
        val title: Dp,
        /** The value under a name, `rowSubtitle`. */
        val value: Dp,
    ) {
        companion object {
            @Composable
            fun current() = TextLines(title = textLineHeight(Font.TextStyle.subheadline), value = textLineHeight(Font.TextStyle.caption))
        }
    }

    /** One way to set the rows, from roomy to tight. */
    private data class Step(
        val laneRow: Dp,
        val rowPadding: Dp,
        val oneLineNames: Boolean,
        /** The lowest a line may get in this step. */
        val minimumValueRow: Dp,
    )

    companion object {
        /** The lowest plot of a line: below it a curve reads as a rule. */
        val minimumPlot: Dp = 26.dp

        /**
         * @param lanes how many rows of bars each lane has, from top to bottom
         * @param labelColumn the width of the column of names where it is fixed
         */
        fun fit(
            height: Dp,
            style: TimelineLayoutStyle,
            lanes: List<Int>,
            values: Int,
            typeSize: DynamicTypeSize,
            lines: TextLines,
            labelColumn: Dp? = null,
        ): TimelineFullChartLayout {
            val extra = TimelineDensity.nameLineHeight(typeSize) - TimelineDensity.nameLineHeight(DynamicTypeSize.large)
            val roomy = TimelineDensity.regular.laneRow + extra
            val tight = TimelineDensity.short.laneRow + extra
            val twoLines = lines.title + lines.value + HLSpace.xxs * 2
            val steps = when (style) {
                TimelineLayoutStyle.board -> listOf(
                    Step(roomy, HLSpace.xs, oneLineNames = false, minimumValueRow = maxOf(TimelineDensity.regular.valueRow, twoLines + HLSpace.xs * 2)),
                    Step(tight, 0.dp, oneLineNames = false, minimumValueRow = twoLines),
                    Step(tight, 0.dp, oneLineNames = true, minimumValueRow = maxOf(minimumPlot, lines.title + HLSpace.xs)),
                )
                TimelineLayoutStyle.stacked -> stackedValueRow(plot = 0.dp, lines = lines).let { around ->
                    listOf(
                        Step(roomy, HLSpace.xs, oneLineNames = false, minimumValueRow = around + TimelineMetrics.valuePlotHeight),
                        Step(tight, HLSpace.xs, oneLineNames = false, minimumValueRow = around + minimumPlot),
                    )
                }
            }
            for (step in steps) {
                val rest = height - fixedHeight(style, lanes, values, step, lines)
                if (rest < step.minimumValueRow * values) continue
                val valueRow = if (values > 0) floor(rest.value / values).dp else step.minimumValueRow
                return TimelineFullChartLayout(density(step, valueRow, style, lines, labelColumn), scrolls = false)
            }
            // Not the tightest step: a chart that scrolls anyway keeps name and value.
            val step = steps[1]
            return TimelineFullChartLayout(density(step, step.minimumValueRow, style, lines, labelColumn), scrolls = true)
        }

        /** The height the board takes with [density], the sum the fit keeps within the chart. */
        fun contentHeight(density: TimelineDensity, style: TimelineLayoutStyle, lanes: List<Int>, values: Int, lines: TextLines): Dp =
            fixedHeight(style, lanes, values, Step(density.laneRow, density.rowPadding, density.oneLineNames, 0.dp), lines) + density.valueRow * values

        /** Everything but the lines: the axis, the lanes, and the rule between the two. */
        private fun fixedHeight(style: TimelineLayoutStyle, lanes: List<Int>, values: Int, step: Step, lines: TextLines): Dp {
            val rule = if (lanes.isNotEmpty() && values > 0) 1.dp + HLSpace.xs * 2 else 0.dp
            return lanes.fold(TimelineMetrics.axisHeight + rule) { sum, rows ->
                sum + when (style) {
                    // The name stands beside its rows and may be the taller of the two.
                    TimelineLayoutStyle.board -> maxOf(step.laneRow * rows, lines.title + step.rowPadding) + step.rowPadding * 2
                    TimelineLayoutStyle.stacked -> lines.title + step.laneRow * rows + HLSpace.xs * 2
                }
            }
        }

        /** A line whose name stands above its plot. */
        private fun stackedValueRow(plot: Dp, lines: TextLines): Dp = HLSpace.xs * 2 + lines.title + HLSpace.xxs + plot

        private fun density(step: Step, valueRow: Dp, style: TimelineLayoutStyle, lines: TextLines, labelColumn: Dp?) = TimelineDensity(
            laneRow = step.laneRow,
            valuePlot = maxOf(minimumPlot - HLSpace.xs, valueRow - HLSpace.xs),
            valueRow = valueRow,
            labelColumn = labelColumn,
            rowPadding = step.rowPadding,
            card = false,
            stackedPlot = if (style == TimelineLayoutStyle.stacked) valueRow - stackedValueRow(plot = 0.dp, lines = lines) else TimelineMetrics.valuePlotHeight,
            isFitted = true,
            oneLineNames = step.oneLineNames,
        )
    }
}
// inlined: at: TextLines.current, from the fonts of this app

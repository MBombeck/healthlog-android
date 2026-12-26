package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.util.localized
import kotlin.math.roundToInt

/** The horizontal lines a chart compares with: a target of the person, or the limits of a guideline. */
data class HLChartReferenceLines(val lines: List<SeriesReferenceLine>, val unit: String, val tintsEdges: Boolean = true) {
    val values: List<Double> get() = lines.map { it.value }.filter { it.isFinite() }

    /** Draws the lines behind or before a series. */
    fun DrawScope.draw(proxy: HLChartProxy) {
        for (line in lines) {
            if (!line.value.isFinite()) continue
            val style = HLReferenceLineStyle(line, tintsEdges)
            val y = proxy.y(line.value)
            drawLine(
                style.tint, Offset(0f, y), Offset(size.width, y), HLChartGrid.thresholdWidth.toPx(),
                pathEffect = if (style.isDashed) PathEffect.dashPathEffect(HLChartGrid.thresholdDash.map { it.toPx() }.toFloatArray()) else null,
            )
        }
    }

    /** The words of the lines over the plot, each above its line at the trailing edge, on the card's own surface. */
    @Composable
    fun BoxScope.Labels(proxy: HLChartProxy) {
        for (line in lines) {
            if (!line.value.isFinite()) continue
            val style = HLReferenceLineStyle(line, tintsEdges)
            Text(
                line.shownLabel,
                Modifier
                    .align(Alignment.TopEnd)
                    .layout { measurable, constraints ->
                        val text = measurable.measure(constraints)
                        val top = (proxy.y(line.value) - text.height - HLSpace.xxs.toPx()).roundToInt().coerceAtLeast(-proxy.origin.y.roundToInt())
                        layout(text.width, text.height) { text.place(0, top) }
                    }
                    .clearAndSetSemantics {
                        contentDescription = style.accessibilityLabel
                        stateDescription = style.accessibilityValue(unit)
                    }
                    .then(if (line.shownLabel.isEmpty()) Modifier else Modifier.background(HLSurface.secondary, Capsule))
                    .padding(horizontal = HLSpace.xxs),
                Font.hlCaption2,
                HLText.secondary,
                lineLimit = 1,
            )
        }
    }

    companion object {
        val none = HLChartReferenceLines(emptyList(), unit = "")

        fun band(
            lower: Double?,
            upper: Double?,
            unit: String,
            label: String = "",
            source: SeriesReferenceLine.Source = SeriesReferenceLine.Source.clinical,
        ): HLChartReferenceLines {
            fun line(value: Double, kind: SeriesReferenceLine.Kind, label: String) =
                SeriesReferenceLine(value, kind, source, SeriesReferenceLine.AppliesTo.`value`, labelKey = "", label = label)
            val lines = listOfNotNull(
                lower?.takeIf { it.isFinite() }?.let { line(it, SeriesReferenceLine.Kind.lower, if (upper == null) label else "") },
                upper?.takeIf { it.isFinite() }?.let { line(it, SeriesReferenceLine.Kind.upper, label) },
            )
            return HLChartReferenceLines(lines, unit, tintsEdges = source == SeriesReferenceLine.Source.personal)
        }
    }
}

/** How one reference line is drawn and spoken. */
data class HLReferenceLineStyle(val line: SeriesReferenceLine, val tintsEdges: Boolean = true) {
    enum class TintRole { upper, lower, neutral }

    val tintRole: TintRole
        get() = if (!tintsEdges) TintRole.neutral else when (line.kind) {
            SeriesReferenceLine.Kind.upper -> TintRole.upper
            SeriesReferenceLine.Kind.lower -> TintRole.lower
            SeriesReferenceLine.Kind.unknown -> TintRole.neutral
        }

    val tint: Color
        get() = when (tintRole) {
            TintRole.upper -> HLChartTints.thresholdHigh
            TintRole.lower -> HLChartTints.thresholdLow
            TintRole.neutral -> HLText.tertiary
        }

    /** A target of the person's own is a solid line. */
    val isDashed: Boolean get() = line.source != SeriesReferenceLine.Source.personal

    val accessibilityLabel: String
        get() = when (line.kind) {
            SeriesReferenceLine.Kind.upper -> localized("chart.referenceLine.a11y.upper")
            SeriesReferenceLine.Kind.lower -> localized("chart.referenceLine.a11y.lower")
            SeriesReferenceLine.Kind.unknown -> localized("chart.referenceLine.a11y.line")
        }

    fun accessibilityValue(unit: String): String {
        val number = RecordedNumber.limitText(line.value, fractionDigits = 1)
        val value = if (unit.isEmpty()) number else "$number $unit"
        return if (line.shownLabel.isEmpty()) value else "$value, ${line.shownLabel}"
    }

    // omitted: labelAlignment: the labels stand at the trailing edge, see Labels
}

package dev.healthlog.android.screens.labs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Color
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.util.rounded
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Where a reading stands on its reference range, as fractions of a scale. The
 * range takes the middle half, so a value just outside it still stands visibly
 * apart; one far outside widens the scale until it fits.
 */
object LabRangeScale {
    data class Placement(
        /** The range from 0 to 1. An end without a bound runs to the edge of the scale. */
        val bandStart: Double,
        val bandEnd: Double,
        val value: Double,
        /** Earlier readings, oldest first. */
        val previous: List<Double>,
        /** The bounds as the server gave them, for the figures under the bar. */
        val low: Double?,
        val high: Double?,
    )

    data class Bounds(val low: Double?, val high: Double?)

    /** What a marker is judged against: the range of the catalogue, else the bounds printed on the report. */
    fun bounds(marker: BiomarkerDTO?, latest: LabResultDTO?) =
        Bounds(marker?.lowerBound ?: latest?.referenceLow, marker?.upperBound ?: latest?.referenceHigh)

    /** More earlier readings than this turn into a smear. */
    const val previousLimit = 5

    /** Room beside a reading that widens the scale. */
    const val edgeRoom = 0.06

    /** Null without a bound, or without a number: a result in words has no place on a scale. */
    fun placement(value: Double?, previous: List<Double>, low: Double?, high: Double?): Placement? {
        if (value == null || !value.isFinite()) return null
        val from = low?.takeIf { it.isFinite() }
        val to = high?.takeIf { it.isFinite() }
        val earlier = previous.filter { it.isFinite() }.takeLast(previousLimit)
        var (lower, upper) = scale(from, to) ?: return null

        val readings = earlier + value
        val least = readings.min()
        val most = readings.max()
        if (least < lower || most > upper) {
            val room = (maxOf(upper, most) - minOf(lower, least)) * edgeRoom
            if (least < lower) lower = least - room
            if (most > upper) upper = most + room
        }
        val width = upper - lower
        if (width <= 0) return null
        fun fraction(number: Double) = ((number - lower) / width).coerceIn(0.0, 1.0)
        return Placement(from?.let(::fraction) ?: 0.0, to?.let(::fraction) ?: 1.0, fraction(value), earlier.map(::fraction), from, to)
    }

    private fun scale(low: Double?, high: Double?): Pair<Double, Double>? = when {
        low != null && high != null && high > low -> {
            val half = (high - low) / 2
            // A range from zero up never reaches below it.
            (if (low >= 0) maxOf(0.0, low - half) else low - half) to high + half
        }
        low != null && high != null -> {
            // A range of one point still gets a scale to see.
            val room = maxOf(abs(low), 1.0) / 2
            minOf(low, high) - room to maxOf(low, high) + room
        }
        high != null -> minOf(0.0, high) to high + maxOf(abs(high), 1.0) / 2
        low != null -> low - maxOf(abs(low), 1.0) / 2 to low + maxOf(abs(low), 1.0)
        else -> null
    }
}

/** The measures of the bar. */
object LabRangeBar {
    val trackHeight = 6.dp
    val valueDot = 10.dp
    val previousDot = 5.dp

    /** Sets the point of the value off the range under it. */
    val valueRing = 2.dp
    val labelGap = HLSpace.xxs

    fun number(value: Double): String = RecordedNumber.limitText(value)
}

/**
 * A quiet track, the range on it, earlier readings as faint points and the
 * reading as one firm point, the bounds in small figures below. Without colour,
 * like every chart: the verdict is the word of the server beside it.
 */
@Composable
fun LabRangeBar(
    placement: LabRangeScale.Placement,
    /** Value, range and verdict in one sentence. */
    accessibilityText: String,
    modifier: Modifier = Modifier,
    /** The ground it stands on, for the ring around the point. */
    surface: Color = HLSurface.secondary,
) {
    val track = HLText.primary.copy(alpha = HLChartGrid.lineOpacity)
    val band = HLChartTints.seriesLow
    val faint = HLChartTints.seriesMid
    val point = HLChartTints.series
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = accessibilityText }) {
        Canvas(Modifier.fillMaxWidth().height(LabRangeBar.valueDot)) {
            val inset = size.height / 2
            // Read from the right, the scale runs that way too.
            fun x(fraction: Double) = place(fraction, size.width, inset).let { if (layoutDirection == LayoutDirection.Rtl) size.width - it else it }
            val height = LabRangeBar.trackHeight.toPx()
            fun capsule(from: Float, length: Float, color: Color) = drawRoundRect(color, Offset(from, inset - height / 2), Size(length, height), CornerRadius(height / 2))
            capsule(inset, maxOf(0f, size.width - 2 * inset), track)
            val start = x(placement.bandStart)
            val end = x(placement.bandEnd)
            capsule(minOf(start, end), maxOf(height, abs(end - start)), band)
            for (earlier in placement.previous) drawCircle(faint, LabRangeBar.previousDot.toPx() / 2, Offset(x(earlier), inset))
            val value = Offset(x(placement.value), inset)
            drawCircle(surface, inset + LabRangeBar.valueRing.toPx(), value)
            drawCircle(point, inset, value)
        }
        Bounds(placement)
    }
}

private fun place(fraction: Double, width: Float, inset: Float): Float = inset + maxOf(0f, width - 2 * inset) * fraction.toFloat()

/** The bounds under the ends of the range; one line in its middle where the two would touch. */
@Composable
private fun Bounds(placement: LabRangeScale.Placement) {
    val low = placement.low?.let(LabRangeBar::number)
    val high = placement.high?.let(LabRangeBar::number)
    val words = when {
        low != null && high != null -> listOf(low, high, localizedString("labs.rangeBar.span %@ %@", low, high))
        high != null -> listOf(localizedString("labs.rangeBar.atMost %@", high))
        low != null -> listOf(localizedString("labs.rangeBar.atLeast %@", low))
        else -> return
    }
    Layout({ for (word in words) Text(word, HLTextRole.chartMark, lineLimit = 1) }, Modifier.padding(top = LabRangeBar.labelGap)) { measurables, constraints ->
        val texts = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        val inset = LabRangeBar.valueDot.toPx() / 2
        val start = place(placement.bandStart, width.toFloat(), inset)
        val end = place(placement.bandEnd, width.toFloat(), inset)
        layout(width, texts.maxOf { it.height }) {
            fun Placeable.under(center: Float) = placeRelative((center - this.width / 2.0).rounded().toInt().coerceIn(0, maxOf(0, width - this.width)), 0)
            when {
                texts.size == 1 -> texts[0].under(if (high != null) end else start)
                end - start >= (texts[0].width + texts[1].width) / 2f + LabRangeBar.valueDot.toPx() -> {
                    texts[0].under(start)
                    texts[1].under(end)
                }
                else -> texts[2].under((start + end) / 2)
            }
        }
    }
}

// inlined: Metrics, labelHeight, drawBounds: LabRangeBar, and Bounds, as high as its figures
// inlined: init 1 of 1: LabRangeScale.placement answers null where there is no bar

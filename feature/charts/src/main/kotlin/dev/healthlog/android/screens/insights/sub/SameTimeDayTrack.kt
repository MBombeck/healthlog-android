package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLChartGrid
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.CoachReadStrip.Baseline.Placement
import dev.healthlog.android.models.SameTimeDayRangeReached

/** Where the total of today and the usual full day stand on one scale from zero. */
object SameTimeDayTrackScale {
    /** The middle half of the usual full day, its median and the total of today, each from 0 to 1. */
    data class Placement(val bandStart: Double, val bandEnd: Double, val median: Double, val today: Double)

    fun placement(today: Double, low: Double, median: Double, high: Double): Placement? {
        if (!listOf(today, low, median, high).all { it.isFinite() }) return null
        val scale = maxOf(high * 1.25, today * 1.05, maxOf(median, 1.0))
        fun fraction(value: Double) = (maxOf(0.0, value) / scale).coerceIn(0.0, 1.0)
        return Placement(bandStart = fraction(minOf(low, high)), bandEnd = fraction(maxOf(low, high)), median = fraction(median), today = fraction(today))
    }
}

/** The total of today against the usual full day: a quiet track, the usual range on it, a line at the usual day, and today filling it up. */
@Composable
fun SameTimeDayTrack(placement: SameTimeDayTrackScale.Placement, reached: SameTimeDayRangeReached) {
    val band = HLChartTints.seriesLow
    val rail = HLText.primary.opacity(HLChartGrid.lineOpacity.toDouble())
    val ink = if (reached == SameTimeDayRangeReached.notYet) HLChartTints.seriesMid else HLChartTints.series
    val line = HLText.primary
    Canvas(Modifier.fillMaxWidth().height(SameTimeDayTrack.tickHeight).testTag("insights.sameTimeBaseline.dayTrack").semantics { hideFromAccessibility() }) {
        val inset = SameTimeDayTrack.tickWidth.toPx() / 2
        val width = maxOf(0f, size.width - 2 * inset)
        val trackHeight = SameTimeDayTrack.trackHeight.toPx()
        fun x(fraction: Double) = inset + width * fraction.toFloat()
        fun bar(color: Color, left: Float, barWidth: Float, height: Float, radius: Float = height / 2) =
            drawRoundRect(color, Offset(left, (size.height - height) / 2), Size(barWidth, height), CornerRadius(radius))
        bar(band, x(placement.bandStart), maxOf(trackHeight, x(placement.bandEnd) - x(placement.bandStart)), SameTimeDayTrack.bandHeight.toPx(), HLRadius.xs.toPx())
        bar(rail, inset, width, trackHeight)
        val fill = x(placement.today) - inset
        if (fill > 0) bar(ink, inset, maxOf(trackHeight, fill), trackHeight)
        bar(line, x(placement.median) - inset, 2 * inset, size.height, inset)
    }
}

object SameTimeDayTrack {
    val trackHeight: Dp = 6.dp

    /** The range stands a little proud of the track, the line prouder. */
    val bandHeight: Dp = 12.dp
    val tickHeight: Dp = 18.dp
    val tickWidth: Dp = 2.dp
}
// inlined: Metrics, draw: SameTimeDayTrack

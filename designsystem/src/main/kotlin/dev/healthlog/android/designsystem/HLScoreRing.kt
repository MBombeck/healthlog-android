package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import kotlin.math.cos
import kotlin.math.sin

object HLScoreRing {
    /** Centre-value scale floor: "100" fits on one line where "84" sat. */
    const val centreValueScaleFloor = 0.6f

    /** The share of the ring the centre value takes at the text size "Large". It grows with the text. */
    internal const val fontRatio = 0.22f

    /** The compact value role: the least the centre value is set in, so it never reads smaller than the label under the ring. */
    internal val compactValueSize: Dp = 17.dp

    /** The centre value's size: it grows with the ring, but never below the compact value role. */
    fun centreValueSize(side: Dp, scaledRatio: Float, compactSize: Dp): Dp = maxOf(compactSize, side * scaledRatio)

    /** The spoken value of a ring: the centre value with the word under it, the percentage when there is neither. */
    fun composedAccessibilityValue(value: String?, label: String?, fraction: Double): String {
        val parts = listOfNotNull(value, label).filter { it.isNotEmpty() }
        return if (parts.isEmpty()) localized("%lld percent", HLNumberFormat.percentValue(ofFraction = fraction)) else parts.joinToString(", ")
    }

    /** The steps of a segmented fill (sleep stages): opacity of the arc's colour, never another hue. */
    internal val opacitySteps = listOf(1.0, 0.7, 0.45, 0.18)
}

/**
 * The ring of every 0 to 100 score. Its colour always means the band
 * ([HLScoreRingTone]); a ring takes no colour from its caller. The arc's length
 * and the number say the value. It is drawn at its value at once, without a
 * sweep, as on iOS.
 *
 * @param side `.frame(width:height:)` on iOS; every caller names it
 * @param label the small word under the value, a unit
 * @param arcDegrees 360 for a ring, less for a gauge; its opening lies at the top, as the arithmetic of iOS puts it. No page of 1.8.0 uses one
 * @param ticks band boundaries from 0 to 1, drawn as hairline marks
 * @param segments a fill in opacity steps of the arc's colour
 * @param compact a row-sized ring without centre text
 * @param accessibilityLabel "Readiness 84 of 100, good"; the value without one
 */
@Composable
fun HLScoreRing(
    fraction: Double,
    side: Dp,
    modifier: Modifier = Modifier,
    value: String? = null,
    label: String? = null,
    arcDegrees: Double = 360.0,
    ticks: List<Double> = emptyList(),
    tone: HLScoreRingTone = HLScoreRingTone.Neutral,
    segments: List<Double>? = null,
    compact: Boolean = false,
    accessibilityLabel: String? = null,
) {
    // Without a score about today the ring draws its track and the dash, whatever it is handed.
    val shownFraction = if (tone.showsTrackOnly) 0.0 else fraction.coerceIn(0.0, 1.0)
    val shownValue = if (tone.showsTrackOnly) HLScoreRingTone.trackOnlyMark else value
    val shownLabel = label.takeUnless { tone.showsTrackOnly }
    val stroke = if (compact) maxOf(2.5.dp, side * HLRing.strokeRatio) else HLRing.derivedStroke(side)
    val track = HLScoreBandPalette.track.color
    val fill = HLScoreBandPalette.arc(tone)
    // The dash is a mark for the eye; the spoken label says what is missing.
    val spokenLabel = accessibilityLabel ?: value.takeUnless { tone.showsTrackOnly }.orEmpty()
    val spokenValue = if (tone.showsTrackOnly) "" else HLScoreRing.composedAccessibilityValue(shownValue, shownLabel, shownFraction)
    Box(
        modifier
            .size(side)
            .clearAndSetSemantics {
                contentDescription = spokenLabel
                if (spokenValue.isNotEmpty() && spokenValue != spokenLabel) stateDescription = spokenValue
            }
            .drawBehind { drawScoreRing(stroke.toPx(), shownFraction, arcDegrees, ticks, segments, track, fill) },
        contentAlignment = Alignment.Center,
    ) {
        // Clear of the stroke and the gap of a gauge.
        if (!compact) CentreLabel(shownValue, shownLabel, side, Modifier.padding(horizontal = side * 0.18f))
    }
}

@Composable
private fun CentreLabel(value: String?, label: String?, side: Dp, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(HLSpace.xxs), Alignment.CenterHorizontally) {
        if (value != null) {
            val size = HLScoreRing.centreValueSize(
                side,
                scaledRatio = scaledMetric(100.dp, relativeTo = Font.TextStyle.title) / 100.dp * HLScoreRing.fontRatio,
                compactSize = scaledMetric(HLScoreRing.compactValueSize),
            )
            HlNumericChange(value, fade = swiftUISnappy(duration = 0.25)) {
                Text(it, font = Font.hlMetric(size).monospacedDigit(), foregroundStyle = HLText.primary, lineLimit = 1, minimumScaleFactor = HLScoreRing.centreValueScaleFloor)
            }
        }
        if (label != null) HLScoreRingCaption(label, HLText.secondary)
    }

/** Track, fill (one arc or segments) and boundary ticks in one pass. A full ring begins at the top and runs clockwise. */
internal fun DrawScope.drawScoreRing(
    stroke: Float,
    fraction: Double,
    arcDegrees: Double,
    ticks: List<Double>,
    segments: List<Double>?,
    trackColor: Color,
    fillColor: Color,
) {
    val radius = (size.minDimension - stroke) / 2
    val sweep = arcDegrees.coerceIn(1.0, 360.0)
    val start = -90 + (360 - sweep) / 2
    fun arc(from: Double, length: Double, color: Color, cap: StrokeCap) = drawArc(
        color, (start + sweep * from).toFloat(), (sweep * length).toFloat(), useCenter = false,
        topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2), style = Stroke(stroke, cap = cap),
    )
    arc(0.0, 1.0, trackColor, StrokeCap.Round)
    if (!segments.isNullOrEmpty()) {
        val total = maxOf(0.0001, segments.sum())
        var cursor = 0.0
        segments.forEachIndexed { index, raw ->
            val length = raw / total * fraction
            if (length > 0) arc(cursor, length, fillColor.opacity(HLScoreRing.opacitySteps[minOf(index, HLScoreRing.opacitySteps.lastIndex)]), StrokeCap.Butt)
            cursor += length
        }
    } else if (fraction > 0) {
        arc(0.0, fraction, fillColor, StrokeCap.Round)
    }
    // Above the track, below the fill, from just inside to just outside the stroke.
    for (tick in ticks) {
        if (tick <= 0 || tick >= 1) continue
        val angle = Math.toRadians(start + sweep * tick)
        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        drawLine(fillColor.opacity(0.40), center + direction * (radius - stroke * 0.55f), center + direction * (radius + stroke * 0.55f), maxOf(1.dp.toPx(), stroke * 0.18f))
    }
}

object HLScoreRingCaption {
    /** Where the word stops growing with the text size. */
    val largestTypeSize = DynamicTypeSize.large

    /** How far the word may shrink, the floor of the caption in [HLRing]. */
    const val minimumScale = HLRing.labelMinimumScale
}

/** The small word under a ring's value. The ring keeps its size at every text size, and so does the word: one line, a little smaller when it is wider than the centre. */
@Composable
internal fun HLScoreRingCaption(label: String, color: Color) = DynamicTypeSizeLimit(HLScoreRingCaption.largestTypeSize) {
    Text(label, font = Font.hlCaption, foregroundStyle = color, lineLimit = 1, minimumScaleFactor = HLScoreRingCaption.minimumScale)
}

// omitted: allowsTightening, truncationMode: Compose has no tracking to give; the text shrinks to the same floor
// omitted: accessibilityValueText: spokenValue, above
// inlined: draw: drawScoreRing
// inlined: hlAnimation: HlNumericChange asks it

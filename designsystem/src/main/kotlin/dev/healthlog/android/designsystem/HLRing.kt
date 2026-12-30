package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized

object HLRing {
    /** The stroke as a share of the ring's side: 60 gives 5, 92 gives 8, 140 gives 12. */
    const val strokeRatio = 0.085f
    val minStroke: Dp = 6.dp

    /** The centre value's size as a share of the ring's side, here and in [HLScoreRing]. It grows with the ring, and the ring with the text where its caller scales it. */
    const val valueRatio = 1f / 3

    /** How far the value may shrink before it is cut: "11/11" once broke at its slash instead. */
    const val valueMinimumScale = 0.6f

    /** The same for the caption, which grows with the text while the ring does not. */
    const val labelMinimumScale = 0.5f

    /** The most the value takes of the inner diameter. */
    const val valueFontCap = 0.42f

    /** The side less both halves of the stroke and a hair of air, so no digit touches it. */
    fun innerDiameter(side: Dp, stroke: Dp): Dp = (side - stroke * 2 - HLSpace.xs).coerceAtLeast(0.dp)

    fun valueFontSize(side: Dp, stroke: Dp): Dp = minOf(side * valueRatio, innerDiameter(side, stroke) * valueFontCap)

    fun derivedStroke(side: Dp): Dp = maxOf(minStroke, side * strokeRatio)
}

/**
 * A ring that fills with a share of something: the doses of today, a target.
 *
 * @param side `.frame(width:height:)` on iOS; every caller names it
 * @param accessibilityLabel the framed label where the visible [label] is a bare word such as "today"
 */
@Composable
fun HLRing(
    progress: Double,
    side: Dp,
    modifier: Modifier = Modifier,
    label: String? = null,
    value: String? = null,
    lineWidth: Dp? = null,
    tint: Color = HLChartTints.series,
    accessibilityLabel: String? = null,
) {
    val share = progress.coerceIn(0.0, 1.0)
    val stroke = lineWidth ?: HLRing.derivedStroke(side)
    val shown by animateFloatAsState(share.toFloat(), hlAnimation(tween(280, easing = EaseOut)), label = "ring")
    val drawn = rememberDrawIn()
    val track = HLText.primary.opacity(HLChartGrid.lineOpacity)
    val spokenValue = value ?: localized("%lld percent", HLNumberFormat.percentValue(ofFraction = share))
    Box(
        modifier
            .size(side)
            .clearAndSetSemantics {
                contentDescription = accessibilityLabel ?: label.orEmpty()
                stateDescription = spokenValue
            }
            .drawBehind {
                val width = stroke.toPx()
                // `Circle().stroke` lies half outside its frame.
                drawCircle(track, size.minDimension / 2, style = Stroke(width))
                val filled = shown * drawn.value
                if (filled > 0) drawArc(tint, -90f, filled * 360, useCenter = false, topLeft = Offset.Zero, size = Size(size.minDimension, size.minDimension), style = Stroke(width, cap = StrokeCap.Round))
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.widthIn(max = HLRing.innerDiameter(side, stroke)), Arrangement.spacedBy(HLSpace.xxs), Alignment.CenterHorizontally) {
            if (value != null) {
                HlNumericChange(value, fade = swiftUISnappy(duration = 0.25)) {
                    Text(it, font = Font.hlMetric(HLRing.valueFontSize(side, stroke)).monospacedDigit(), foregroundStyle = HLText.primary, lineLimit = 1, minimumScaleFactor = HLRing.valueMinimumScale)
                }
            }
            if (label != null) Text(label, HLTextRole.compactUnit, lineLimit = 1, minimumScaleFactor = HLRing.labelMinimumScale)
        }
    }
}

// omitted: allowsTightening: Compose has no tracking to give; the text shrinks to the same floor
// omitted: accessibilityLabelText: contentDescription, above

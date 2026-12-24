package dev.healthlog.android.designsystem

import android.app.UiModeManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlin.math.max
import kotlin.math.min

object HLCycleRing {
    /** What the ring shows. Days count from 1. */
    data class Model(
        val cycleLengthDays: Int,
        val dayOfCycle: Int,
        /** False where no place on the ring may be claimed: the arcs stay, the marker goes. */
        val showsDayMarker: Boolean = true,
        val segments: List<Segment>,
        val predictedOvulationDay: Int? = null,
        val fertileWindow: IntRange? = null,
        val centerTitle: String,
        val centerSubtitle: String,
    ) {
        data class Segment(val phase: CyclePhasePalette.Phase, val dayRange: IntRange)

        val length: Int get() = max(1, cycleLengthDays)
        val day: Int get() = dayOfCycle.coerceIn(1, length)

        /** The phase of [day], for the colour of the marker. */
        internal val currentPhase: CyclePhasePalette.Phase
            get() = segments.firstOrNull { day in it.dayRange }?.phase ?: CyclePhasePalette.Phase.luteal
    }

    enum class Motion {
        /** The marker of the day pulses, and the light around it with it. */
        breathe,
        none,
    }

    /** On each side of the square, as room for the light around the marker. */
    private const val haloInsetFraction = 0.18

    /** The share of the square the ring itself takes. */
    const val drawnFraction: Double = 1 - 2 * haloInsetFraction

    /** The middle of a day, clockwise from twelve o'clock, in degrees. */
    fun dayToAngle(day: Int, cycleLength: Int): Double {
        val length = max(1, cycleLength)
        return (day.coerceIn(1, length) - 0.5) / length * 360.0
    }

    /** The share of the circle where [range] begins and ends. */
    fun dayRangeToArc(range: IntRange, cycleLength: Int): Pair<Double, Double> {
        val length = max(1, cycleLength)
        val low = range.first.coerceIn(1, length)
        val high = min(max(low, range.last), length)
        return (low - 1).toDouble() / length to high.toDouble() / length
    }

    /** From HLRing: a share of the side, never thinner than 6. */
    internal fun derivedStroke(forSide: Dp): Dp = max(6f, forSide.value * 0.085f).dp
}

/**
 * The cycle as a ring: the phases as arcs, the day as a marker on them, the
 * fertile days as a dotted line inside, the words in the middle. It breathes
 * for a few seconds after it appears and then stands still.
 */
@Composable
fun HLCycleRing(
    model: HLCycleRing.Model,
    accessibilityLabel: String,
    accessibilityValue: String,
    modifier: Modifier = Modifier,
    motion: HLCycleRing.Motion = HLCycleRing.Motion.breathe,
    glow: HLCycleRingGlow = HLCycleRingGlow.standard,
) {
    val context = LocalContext.current
    val reduceMotion = LocalAccessibilityReduceMotion.current
    var atRest by remember { mutableStateOf(false) }
    if (motion != HLCycleRing.Motion.none || glow != HLCycleRingGlow.off) CycleRingMotionWindow { atRest = it }
    val lowPower = remember(context) { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }
    val moves = motion == HLCycleRing.Motion.breathe && HLCycleRingMotion.movesNow(reduceMotion, lowPower, atRest)
    val dimmed = remember(context) { Build.VERSION.SDK_INT >= 34 && (context.getSystemService(UiModeManager::class.java)?.contrast ?: 0f) > 0.5f }

    // The last moving frame eases into the still one.
    val still by animateFloatAsState(if (moves) 0f else 1f, tween((HLCycleRingMotion.settleSeconds * 1000).toInt(), easing = EaseOut), label = "still")
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(moves) {
        while (moves) {
            pulse.animateTo(1f, tween(2500, easing = EaseInOut))
            pulse.animateTo(0f, tween(2500, easing = EaseInOut))
        }
    }
    val time by rememberGlowTime(active = moves && glow.bloom)
    val scheme = HLAppearance.colorScheme

    BoxWithConstraints(
        modifier.aspectRatio(1f).clearAndSetSemantics {
            contentDescription = accessibilityLabel
            stateDescription = accessibilityValue
        },
        contentAlignment = Alignment.Center,
    ) {
        val outer = min(maxWidth, maxHeight)
        val side = outer * HLCycleRing.drawnFraction.toFloat()
        val stroke = HLCycleRing.derivedStroke(forSide = side)
        Canvas(Modifier.fillMaxSize()) {
            val geometry = RingGeometry(side.toPx(), stroke.toPx(), model, scheme)
            val breath = HLCycleRingGlowMath.lerp(HLCycleRingGlowMath.breath(time), 0.5, still.toDouble())
            if (glow.bloom && model.showsDayMarker) drawBloomHalo(geometry, breath, dimmed)
            drawTrack(geometry)
            drawArcs(geometry)
            model.fertileWindow?.let { drawFertileBand(geometry, it) }
            if (model.showsDayMarker) drawDayMarker(geometry, pulse.value, still)
            if (glow.ovulationSparkle && model.showsDayMarker && model.predictedOvulationDay == model.day) drawOvulationSparkle(geometry, still.toDouble())
        }
        // The words wrap between each other and never end in dots.
        val inset = stroke * 2 + HLSpace.lg
        Column(
            Modifier.width((side - inset * 2).coerceAtLeast(0.dp)).padding(horizontal = HLSpace.sm),
            Arrangement.spacedBy(HLSpace.xs), Alignment.CenterHorizontally,
        ) {
            TextEnvironment(foregroundStyle = HLText.primary) {
                HLWholeWordText(model.centerTitle, Modifier.fillMaxWidth(), Font.hlMetric(Font.TextStyle.title), Alignment.CenterHorizontally)
            }
            TextEnvironment(foregroundStyle = HLText.secondary) {
                HLWholeWordText(model.centerSubtitle, Modifier.fillMaxWidth(), Font.hlSubhead, Alignment.CenterHorizontally)
            }
        }
    }
}

/** The measures of one drawing, in pixels. */
internal class RingGeometry(val side: Float, val stroke: Float, val model: HLCycleRing.Model, val scheme: ColorScheme) {
    val dotRatio = 1.15f
    val markerRadius: Float get() = (side - stroke) / 2
    val tint get() = CyclePhasePalette.tint(model.currentPhase, scheme)

    fun DrawScope.marker(): Offset {
        val (dx, dy) = HLCycleRingGlowMath.markerUnitVector(model.day, model.length)
        return Offset(center.x + dx.toFloat() * markerRadius, center.y + dy.toFloat() * markerRadius)
    }

    /** Not smaller than 8. */
    fun DrawScope.dot(): Float = max(8.dp.toPx(), stroke * dotRatio)
}

private fun DrawScope.drawTrack(ring: RingGeometry) =
    drawCircle(HLText.primary.opacity(HLChartGrid.lineOpacity), ring.side / 2, center, style = Stroke(ring.stroke))

private fun DrawScope.drawArcs(ring: RingGeometry) {
    for (segment in ring.model.segments) {
        drawTrim(CyclePhasePalette.tint(segment.phase, ring.scheme), segment.dayRange, ring.model.length, ring.side / 2, Stroke(ring.stroke, cap = StrokeCap.Butt))
    }
}

/** A dotted line inside the arcs. */
private fun DrawScope.drawFertileBand(ring: RingGeometry, window: IntRange) = drawTrim(
    CyclePhasePalette.soft(CyclePhasePalette.Phase.ovulatory, ring.scheme, opacity = 0.55),
    window,
    ring.model.length,
    ring.side / 2 - ring.stroke * 1.6f,
    Stroke(
        width = max(1.5.dp.toPx(), ring.stroke * 0.22f),
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), max(3.dp.toPx(), ring.stroke * 0.5f))),
    ),
)

private fun DrawScope.drawTrim(color: androidx.compose.ui.graphics.Color, days: IntRange, length: Int, radius: Float, style: Stroke) {
    val (start, end) = HLCycleRing.dayRangeToArc(days, length)
    drawArc(
        color, startAngle = (start * 360 - 90).toFloat(), sweepAngle = ((end - start) * 360).toFloat(), useCenter = false,
        topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2, radius * 2), style = style,
    )
}

/** A soft halo and the marker on it. Both grow a little and come back while the ring breathes. */
private fun DrawScope.drawDayMarker(ring: RingGeometry, pulse: Float, still: Float) {
    fun moving(from: Float, to: Float, rest: Float) = lerp(lerp(from, to, pulse), rest, still)
    val place = with(ring) { marker() }
    val dot = with(ring) { dot() }
    drawCircle(ring.tint.opacity(moving(0.22f, 0.06f, 0.16f)), dot * 1.2f * moving(1f, 1.18f, 1f), place)
    val radius = dot / 2 * moving(1f, 1.12f, 1f)
    drawCircle(ring.tint, radius, place)
    drawCircle(HLSurface.secondary, radius, place, style = Stroke(max(1.5.dp.toPx(), ring.stroke * 0.18f)))
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

// omitted: tracer, sheen, ArcsLayer, tracerEnabled, currentDay, tracerProgress, tracerOverlay, HLCycleRingSheenLayer: motions no page of the app uses, on iOS neither
// omitted: Ambiance, ambiance, meshAdjacentPhase: a backdrop no page of the app switches on, on iOS neither
// omitted: overlayGlowGroup, activePhaseArc: the sweep belongs to the motion `sheen`
// omitted: HLAmbientMesh: the backdrop
// inlined: HLGlowDriver, HLBloomHalo: rememberGlowTime and drawBloomHalo
// inlined: glowGroup, geometryGroup, TrackRing, FertileBand, DayMarker, bloomBreathes, centerContent: one canvas and the words over it

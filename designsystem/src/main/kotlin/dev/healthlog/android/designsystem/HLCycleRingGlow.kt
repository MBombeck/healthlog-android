package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The light around the ring, on top of any motion. */
data class HLCycleRingGlow(val bloom: Boolean = true, val ovulationSparkle: Boolean = true) {
    companion object {
        val off = HLCycleRingGlow(bloom = false, ovulationSparkle = false)
        val standard = HLCycleRingGlow()
    }
}

object HLCycleRingGlowMath {
    /** 0 to 1 and back, [t] and [period] in seconds. */
    fun breath(t: Double, period: Double = 5.5): Double = 0.5 + 0.5 * sin(t * 2 * PI / period)

    fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    /** From the middle of the ring towards [day], one long. */
    fun markerUnitVector(day: Int, cycleLength: Int): Pair<Double, Double> {
        val radians = (HLCycleRing.dayToAngle(day, cycleLength) - 90.0) * PI / 180.0
        return cos(radians) to sin(radians)
    }
}

object HLCycleRingMotion {
    /** How long the ring moves after it appears. */
    const val activeSeconds = 12.0

    /** From the last moving frame to the still one. */
    const val settleSeconds = 1.2

    /** Never where the person wants less motion, never while the battery is saved. */
    fun movesNow(reduceMotion: Boolean, lowPower: Boolean, atRest: Boolean): Boolean = !reduceMotion && !lowPower && !atRest
}

/** Opens each time the ring appears and closes by itself. */
@Composable
internal fun CycleRingMotionWindow(onRest: (Boolean) -> Unit) = LaunchedEffect(Unit) {
    onRest(false)
    delay(HLCycleRingMotion.activeSeconds.seconds)
    onRest(true)
}

/** The seconds that pass while [active], twenty times in each: slow light needs no more. */
@Composable
internal fun rememberGlowTime(active: Boolean): State<Double> {
    val time = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(active) {
        while (active) {
            withFrameNanos { now -> if (now / 1e9 - time.doubleValue >= 1.0 / 20) time.doubleValue = now / 1e9 }
        }
    }
    return time
}

/** The light the marker throws on the ring. It grows and brightens with [breath]. */
internal fun DrawScope.drawBloomHalo(ring: RingGeometry, breath: Double, dimmed: Boolean) {
    val dark = ring.scheme == ColorScheme.dark
    val opacity = HLCycleRingGlowMath.lerp(if (dark) 0.16 else 0.10, if (dark) 0.30 else 0.20, breath) * (if (dimmed) 0.7 else 1.0)
    val radius = ring.side * 0.30f * HLCycleRingGlowMath.lerp(0.92, 1.08, breath).toFloat()
    val place = with(ring) { marker() }
    val light = Brush.radialGradient(0f to ring.tint.opacity(opacity), 0.45f to ring.tint.opacity(opacity * 0.45), 1f to ring.tint.opacity(0.0), center = place, radius = radius)
    drawCircle(light, radius, place, blendMode = if (dark) BlendMode.Plus else BlendMode.Screen)
}

/** On the day of the ovulation the marker shines a little more. */
internal fun DrawScope.drawOvulationSparkle(ring: RingGeometry, still: Double) {
    val peak = if (ring.scheme == ColorScheme.dark) 0.45 else 0.30
    // Swift counts the rise from the year 2001, so a moving ring always shows its end: three fifths of the peak.
    val opacity = 0.12 + HLCycleRingGlowMath.lerp(peak * 0.6, 0.0, still)
    val dot = with(ring) { dot() }
    val radius = dot * 1.8f * HLCycleRingGlowMath.lerp(1.25, 1.1, still).toFloat()
    val place = with(ring) { marker() }
    val light = Brush.radialGradient(0f to ring.tint.opacity(opacity), 0.5f to ring.tint.opacity(opacity * 0.5), 1f to ring.tint.opacity(0.0), center = place, radius = radius)
    drawCircle(light, radius, place, blendMode = BlendMode.Plus)
}

// omitted: Ambiance, withMesh, mesh, HLAmbientMesh, warm, warm2, colors: a backdrop no page of the app switches on, on iOS neither
// omitted: arc: the light that travels, see below
// omitted: sweep, HLSpecularSweep, HLCycleRingSheenLayer, angle: the light that travels belongs to the motion `sheen`, which no page of the app uses, on iOS neither
// inlined: baseRadius, content, markerRadius, stroke: RingGeometry and the drawing
// inlined: Glow, motionActiveSeconds, motionSettleSeconds: HLCycleRingGlow and HLCycleRingMotion
// inlined: HLGlowDriver, HLBloomHalo, HLOvulationSparkle, HLCycleRingMotionWindow, HLCycleRingMotionTimer: rememberGlowTime, drawBloomHalo, drawOvulationSparkle and CycleRingMotionWindow

package dev.healthlog.android.designsystem

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every spring and curve is, at every moment, where SwiftUI's is. */
class MotionCurveTest {
    // The threshold only says when a spring may stop; here it has to run on.
    private fun endless(response: Double, dampingFraction: Double) = swiftUISpring(response, dampingFraction, visibilityThreshold = 0.00001f)

    private val specs: Map<String, AnimationSpec<Float>> = mapOf(
        "HLMotion.spring" to HLMotion.spring<Float>(),
        "HLMotion.snap" to HLMotion.snap<Float>(),
        "HLMotion.smooth" to HLMotion.smooth<Float>(),
        "HLMotion.progress" to HLMotion.progress<Float>(),
        "row.press" to swiftUISnappy<Float>(duration = 0.016),
        "row.release" to endless(0.3, 0.7),
        "card.press" to tween<Float>(140, easing = EaseOut),
        "card.release" to endless(0.45, 0.78),
        "lens" to HLGlassPeriodSegments.lensAnimation<Float>(reduceMotion = false),
        "number" to swiftUISnappy<Float>(0.3),
        "compliance" to swiftUISmooth<Float>(0.4),
        "smooth" to swiftUISmooth<Float>(),
        "sheet" to endless(0.42, 0.92),
        "rubberBand.back" to spring(stiffness = 300f, visibilityThreshold = 0.00001f),
        "rubberBand.end" to spring(stiffness = 120f, visibilityThreshold = 0.00001f),
    )

    @Test
    fun `every curve is the one of iOS`() {
        assertEquals(SwiftMotion.names, specs.keys)
        for ((name, spec) in specs) {
            val animation = TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f)
            val swift = SwiftMotion.curve(name)
            for (time in 0L..1000L step 8) {
                // A token that names no threshold stops within a hundredth of its rest.
                val tolerance = if (time * 1_000_000 >= animation.durationNanos) 0.0101 else 0.001
                assertEquals("$name after $time ms", swift(time), animation.getValueFromNanos(time * 1_000_000).toDouble(), tolerance)
            }
        }
    }
}

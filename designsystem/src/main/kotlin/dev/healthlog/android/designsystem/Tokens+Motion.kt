package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring as composeSpring
import androidx.compose.animation.core.tween
import kotlin.math.PI
import kotlin.math.pow

/**
 * The motions of the app. Functions, not constants: a Compose animation is
 * typed by what it moves, a SwiftUI one is not.
 */
object HLMotion {
    fun <T> spring(): FiniteAnimationSpec<T> = swiftUISpring(response = 0.3, dampingFraction = 0.78)
    fun <T> snap(): FiniteAnimationSpec<T> = swiftUISnappy(duration = 0.22, extraBounce = 0.05)
    fun <T> smooth(): FiniteAnimationSpec<T> = tween(durationMillis = 180, easing = EaseInOut)

    /** Seconds. */
    const val progressDuration = 0.28
    fun <T> progress(): FiniteAnimationSpec<T> = tween(durationMillis = 280, easing = EaseOut)

    const val parallaxRate = 1.3f
    const val parallaxFadeDistance = 80f
    const val parallaxFadeFloor = 0.6f
}

object HLOpacity {
    const val surfaceTintWeak = 0.08f
    const val surfaceTintStrong = 0.18f
    const val disabled = 0.5f
    const val locked = 0.7f
}

/** `Animation.spring(response:dampingFraction:)`. SwiftUI's mass is 1, as is Compose's. */
fun <T> swiftUISpring(response: Double, dampingFraction: Double, visibilityThreshold: T? = null): SpringSpec<T> =
    composeSpring(
        dampingRatio = dampingFraction.toFloat(),
        stiffness = (2 * PI / response).pow(2).toFloat(),
        visibilityThreshold = visibilityThreshold,
    )

/** `Animation.snappy(duration:extraBounce:)`: a spring with a bounce of 0.15 plus the extra. */
fun <T> swiftUISnappy(duration: Double = 0.5, extraBounce: Double = 0.0): SpringSpec<T> =
    swiftUISpring(response = duration, dampingFraction = 1 - (0.15 + extraBounce))

/** `Animation.smooth(duration:)`: a spring without a bounce, not an easing curve. */
fun <T> swiftUISmooth(duration: Double = 0.5): SpringSpec<T> = swiftUISpring(response = duration, dampingFraction = 1.0)

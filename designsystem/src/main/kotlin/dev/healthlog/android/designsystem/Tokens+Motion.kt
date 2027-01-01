package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring as composeSpring
import androidx.compose.animation.core.tween
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

    /** A series or a ring that is seen for the first time. Not from iOS, where both stand there at once. */
    fun <T> draw(): FiniteAnimationSpec<T> = tween(durationMillis = 600, easing = EaseOut)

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

/**
 * The motions the system draws on iOS. No Swift file names their values and
 * nobody has measured them, so these are estimates: a recording of the iPhone
 * replaces them, never a guess by eye. All of them stand here.
 */
internal object UnmeasuredMotion {
    /** The page of another tab, which comes up in place. */
    fun tab(): FiniteAnimationSpec<Float> = tween(durationMillis = 160, easing = EaseOut)

    /** A tile that scrolls in: from this size, and whole once it is this far clear of the tab bar. */
    const val scrollEntranceScale = 0.96f
    val scrollEntranceDistance: Dp = 40.dp

    /** A sheet that rises, settles or goes, and a full screen cover. In pixels. */
    fun sheet(): SpringSpec<Float> = swiftUISpring(response = 0.42, dampingFraction = 0.92, visibilityThreshold = 0.5f)

    /** How much of its way a sheet, and how much of its size a cover gives to the back gesture. */
    const val sheetFollowsBack = 0.18f
    const val coverFollowsBack = 0.1f

    /** A page pushed inside a sheet, from 1 (beside it) to 0 (in its place). */
    fun push(): SpringSpec<Float> = swiftUISmooth(duration = 0.35, visibilityThreshold = 0.0005f)

    /** How dark the page below becomes while another one slides over it. The way itself is `NavigationMotion`. */
    val pageShade: Color = Color.Black.copy(alpha = 0.1f)

    /** A menu that grows out of its button. */
    fun menu(): SpringSpec<Float> = swiftUISpring(response = 0.3, dampingFraction = 0.82)

    /** A menu that goes is quicker than one that comes, and follows the back gesture by a part of its way. */
    fun menuGoes(): FiniteAnimationSpec<Float> = tween(160, easing = EaseOut)
    const val menuFollowsBack = 0.4f

    /** A long press: how dark and how blurred the page becomes behind what was pressed, and how much that grows. */
    const val contextShade = 0.22f
    val contextBlur: Dp = 20.dp
    const val contextLift = 1.02f

    /** The knob of a switch and the colour of its track. */
    fun knob(): SpringSpec<Dp> = swiftUISpring(response = 0.3, dampingFraction = 0.85)
    fun track(): SpringSpec<Color> = swiftUISmooth(duration = 0.25)

    /** The capsule under the chosen segment, counted in segments. */
    fun segment(): SpringSpec<Float> = swiftUISnappy(duration = 0.3, visibilityThreshold = 0.001f)

    /** A row of a list that is swiped aside, opens or closes. In pixels. */
    fun swipe(): SpringSpec<Float> = swiftUISpring(response = 0.35, dampingFraction = 0.9, visibilityThreshold = 0.5f)

    /** The bounce of a symbol: how large it becomes, the way up and the way back. */
    const val bounceScale = 1.2f
    fun bounceUp(): SpringSpec<Float> = swiftUISpring(response = 0.15, dampingFraction = 1.0, visibilityThreshold = 0.001f)
    fun bounceDown(): SpringSpec<Float> = swiftUISpring(response = 0.3, dampingFraction = 0.6, visibilityThreshold = 0.001f)

    /** How far a plain button dims under the finger. It also dims at once, where iOS may take a moment. */
    const val plainButtonOpacity = 0.75f

    // Not drawn yet for the same reason: how a menu, a calendar and the wheels
    // of a clock go, how an alert comes and goes, the knob of a switch under a finger that drags it.
}

/**
 * Lets an animation run although animations are turned off: for the soft fade
 * iOS puts in the place of a motion, and for a spinner. Android says "off"
 * with a duration scale of 0, and Compose then ends every animation in its
 * first frame.
 */
internal object RunsWithoutMotion : MotionDurationScale {
    override val scaleFactor = 1f
}

/**
 * `Animation.spring(response:dampingFraction:)`. SwiftUI's mass is 1, as is
 * Compose's. A spring stops once it is nearer to its end than
 * [visibilityThreshold], which jumps the rest: name one of at most 2 % of the
 * way. Without one it is 0.01, right for an opacity, far too much for a scale.
 */
fun <T> swiftUISpring(response: Double, dampingFraction: Double, visibilityThreshold: T? = null): SpringSpec<T> =
    composeSpring(
        dampingRatio = dampingFraction.toFloat(),
        stiffness = (2 * PI / response).pow(2).toFloat(),
        visibilityThreshold = visibilityThreshold,
    )

/** `Animation.snappy(duration:extraBounce:)`: a spring with a bounce of 0.15 plus the extra. */
fun <T> swiftUISnappy(duration: Double = 0.5, extraBounce: Double = 0.0, visibilityThreshold: T? = null): SpringSpec<T> =
    swiftUISpring(response = duration, dampingFraction = 1 - (0.15 + extraBounce), visibilityThreshold = visibilityThreshold)

/** `Animation.smooth(duration:)`: a spring without a bounce, not an easing curve. */
fun <T> swiftUISmooth(duration: Double = 0.5, visibilityThreshold: T? = null): SpringSpec<T> =
    swiftUISpring(response = duration, dampingFraction = 1.0, visibilityThreshold = visibilityThreshold)

package dev.healthlog.android.designsystem

import androidx.compose.animation.core.AnimationScope
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sqrt
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

/** The resistance of UIScrollView past its edge: half of the way at first, never more than the height of the view. */
internal fun rubberBand(distance: Float, dimension: Float): Float {
    if (dimension <= 0f || distance == 0f) return 0f
    return (1 - 1 / (abs(distance) * RUBBER_BAND / dimension + 1)) * dimension * sign(distance)
}

private const val RUBBER_BAND = 0.55f
private val halfPixel = Offset(0.5f, 0.5f)

/**
 * Scrolling past the end the way iOS does it: the content follows the finger
 * with growing resistance and comes back, a fling that reaches the end swings
 * past it, and one that throws the content back into the page scrolls on.
 * [onPull] hears how far the content is pulled down, for the refresh.
 *
 * The three ways back and their numbers are those of `CupertinoOverscrollEffect`
 * in Compose Multiplatform (JetBrains, Apache-2.0), which rebuilds UIScrollView.
 */
internal class RubberBandOverscroll(private val onPull: (Float) -> Unit) : OverscrollEffect {
    /** How far the finger has gone past the edge, before the resistance. */
    private var past by mutableStateOf(Offset.Zero)
    private var viewport = Size.Zero
    private var density = 1f

    /** The way back while it lasts. A finger ends it where it is. */
    private var flight: Job? = null

    /** What a fling could not scroll in its last frame. The swing past the end begins with it. */
    private var unscrolled = Offset.Zero

    private val shift: Offset get() = Offset(rubberBand(past.x, viewport.width), rubberBand(past.y, viewport.height))

    override val isInProgress: Boolean get() = past != Offset.Zero

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta).also { unscrolled = delta - it }
        flight?.cancel()
        // The way back first undoes the stretch.
        val undone = Offset(undo(past.x, delta.x), undo(past.y, delta.y))
        if (undone != Offset.Zero) move(past + undone)
        val left = delta - undone
        val scrolled = performScroll(left)
        val over = left - scrolled
        if (over != Offset.Zero) move(past + over)
        return delta
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        val speed = Offset(velocity.x, velocity.y)
        val isStretchedFurther = isInProgress && past.along(speed) > 0f
        val available = when {
            !isInProgress -> velocity
            // The page has nothing left to scroll that way. Whoever stands around it still hears that the finger is gone.
            isStretchedFurther -> Velocity.Zero
            else -> comeBack(speed)
        }
        unscrolled = Offset.Zero
        val left = available - performFling(available)
        if (!isInProgress && unscrolled == Offset.Zero) return
        val swing = if (isStretchedFurther) speed else Offset(left.x, left.y)
        fly(past + unscrolled, swing, spring(stiffness = 120f, visibilityThreshold = halfPixel))
    }

    /** Lets the stretch go. Returns the speed the edge is crossed with, for the page to scroll on. */
    private suspend fun comeBack(speed: Offset): Velocity {
        val from = past
        val way = from.getDistance() / density
        val isThrown = speed.getDistance() / density >= sqrt(300f) * way
        val spec: AnimationSpec<Offset> = if (isThrown) {
            spring(stiffness = 300f, visibilityThreshold = halfPixel)
        } else {
            tween(durationMillis = 200 + (200 * (way / 120).coerceAtMost(1f)).toInt(), easing = { 1 - exp(-6.625f * it) })
        }
        var rest = Velocity.Zero
        fly(from, speed, spec) {
            if (from.along(value) < 0f) {
                rest = Velocity(velocity.x, velocity.y)
                cancelAnimation()
            }
        }
        return rest
    }

    /** From [from] back to the edge, also with animations turned off, as every fling. */
    private suspend fun fly(from: Offset, speed: Offset, spec: AnimationSpec<Offset>, onFrame: AnimationScope<Offset, AnimationVector2D>.() -> Unit = {}) {
        withContext(RunsWithoutMotion) {
            flight = coroutineContext[Job]
            AnimationState(Offset.VectorConverter, from, speed).animateTo(Offset.Zero, spec) {
                move(value)
                onFrame()
            }
        }
        move(Offset.Zero)
    }

    /** Above zero when [other] points the same way. */
    private fun Offset.along(other: Offset): Float = x * other.x + y * other.y

    private fun undo(past: Float, delta: Float): Float = when {
        past == 0f || sign(past) == sign(delta) -> 0f
        abs(delta) > abs(past) -> -past
        else -> delta
    }

    private fun move(to: Offset) {
        past = to
        onPull(maxOf(0f, shift.y))
    }

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val content = measurable.measure(constraints)
            viewport = IntSize(content.width, content.height).toSize()
            this@RubberBandOverscroll.density = density
            return layout(content.width, content.height) {
                content.placeWithLayer(0, 0) {
                    translationX = shift.x
                    translationY = shift.y
                }
            }
        }
    }
}

/** What every scrolling view in the app is given. */
internal class RubberBandOverscrollFactory(private val onPull: (Float) -> Unit = {}) : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = RubberBandOverscroll(onPull)
    override fun hashCode(): Int = onPull.hashCode()
    override fun equals(other: Any?): Boolean = other is RubberBandOverscrollFactory && other.onPull === onPull
}

@Composable
internal fun rememberRubberBandOverscrollFactory(): OverscrollFactory = remember { RubberBandOverscrollFactory() }

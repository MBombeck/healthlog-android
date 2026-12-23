package dev.healthlog.android.designsystem

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateTo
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
import kotlin.math.sign

/** The resistance of UIScrollView past its edge: half of the way at first, never more than the height of the view. */
internal fun rubberBand(distance: Float, dimension: Float): Float {
    if (dimension <= 0f || distance == 0f) return 0f
    return (1 - 1 / (abs(distance) * RUBBER_BAND / dimension + 1)) * dimension * sign(distance)
}

private const val RUBBER_BAND = 0.55f

/**
 * Scrolling past the end the way iOS does it: the content follows the finger
 * with growing resistance and springs back, and a fling that reaches the end
 * carries on past it for a moment. [onPull] hears how far the content is
 * pulled down, for the refresh.
 */
internal class RubberBandOverscroll(private val onPull: (Float) -> Unit) : OverscrollEffect {
    /** How far the finger has gone past the edge, before the resistance. */
    private var past by mutableStateOf(Offset.Zero)
    private var viewport = Size.Zero

    private val shift: Offset get() = Offset(rubberBand(past.x, viewport.width), rubberBand(past.y, viewport.height))

    override val isInProgress: Boolean get() = past != Offset.Zero

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta)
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
        if (isInProgress) {
            springBack(Offset(velocity.x, velocity.y))
            return
        }
        val left = velocity - performFling(velocity)
        if (abs(left.x) > 1f || abs(left.y) > 1f) springBack(Offset(left.x, left.y))
    }

    private fun undo(past: Float, delta: Float): Float = when {
        past == 0f || sign(past) == sign(delta) -> 0f
        abs(delta) > abs(past) -> -past
        else -> delta
    }

    private fun move(to: Offset) {
        past = to
        onPull(maxOf(0f, shift.y))
    }

    /** The settling of UIScrollView: critically damped, a little over half a second. */
    private suspend fun springBack(velocity: Offset) {
        AnimationState(Offset.VectorConverter, past, velocity * RUBBER_BAND)
            .animateTo(Offset.Zero, swiftUISpring(response = 0.575, dampingFraction = 1.0, visibilityThreshold = Offset(0.5f, 0.5f))) { move(value) }
        move(Offset.Zero)
    }

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val content = measurable.measure(constraints)
            viewport = IntSize(content.width, content.height).toSize()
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

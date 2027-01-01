package dev.healthlog.android.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.RawRepresentable

object HLSkeleton {
    /** The outline of what is about to land: text rows, labels, avatars. */
    enum class Shape(override val rawValue: String) : RawRepresentable { rect("rect"), capsule("capsule"), circle("circle") }
}

/**
 * Shape-aware loading placeholder: a soft light sweeps across the outline of
 * the content that is about to land. With animations turned off it stands
 * still in a middle tone.
 */
@Composable
fun HLSkeleton(shape: HLSkeleton.Shape = HLSkeleton.Shape.rect, modifier: Modifier = Modifier, width: Dp? = null, height: Dp = 16.dp, cornerRadius: Dp = 8.dp) {
    val loading = localizedString("Loading")
    val outline = when (shape) {
        HLSkeleton.Shape.rect -> RoundedRectangle(cornerRadius)
        HLSkeleton.Shape.capsule -> Capsule
        HLSkeleton.Shape.circle -> Circle
    }
    val light = HLText.primary
    val shimmer = if (LocalAccessibilityReduceMotion.current) {
        Modifier.background(light.opacity(0.05))
    } else {
        val phase = rememberSkeletonPhase()
        Modifier.drawBehind {
            val start = phase.floatValue * 200.dp.toPx()
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, light.opacity(0.10), Color.Transparent), startX = start, endX = start + size.width))
        }
    }
    Box(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .height(if (shape == HLSkeleton.Shape.circle) width ?: height else height)
            .clearAndSetSemantics {
                testTag = "skeleton.${shape.rawValue}"
                contentDescription = loading
            }
            .clip(outline)
            .background(HLSurface.tertiary)
            .then(shimmer),
    )
}
private val sweep = TargetBasedAnimation(infiniteRepeatable(tween(1200, easing = LinearEasing)), Float.VectorConverter, -1f, 1f)

/** Read off the clock of the screen, not off the moment a block appeared: so one light passes over all of them. */
@Composable
private fun rememberSkeletonPhase(): FloatState {
    val phase = remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameNanos { phase.floatValue = sweep.getValueFromNanos(it) } }
    return phase
}
// inlined: SkeletonShimmer: the view that draws it is the function HLSkeleton itself

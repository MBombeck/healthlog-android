package dev.healthlog.android.designsystem

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

// omitted: HLMaterialBackground, resolved: a view behind the content there, the modifier hlMaterialBackground here
// omitted: withHLAnimation: Compose animates the value that moves, not a block that changes it; the spec comes from hlAnimation

/** `.hlAnimation(_:value:)`: [animation], or none where the person has turned animations off. */
@Composable
@ReadOnlyComposable
fun <T> hlAnimation(animation: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> =
    if (LocalAccessibilityReduceMotion.current) snap() else animation

/**
 * The tap area of a control with a small glyph: 44 points each way, without
 * making the glyph larger. A control that is large enough stays as it is.
 * Android asks for 48; `clickable` takes taps that far around on its own.
 */
fun Modifier.hlMinimumHitTarget(): Modifier = defaultMinSize(minWidth = HLHitTarget.minimum, minHeight = HLHitTarget.minimum)

/** What a translucent surface has to paint: glass, or the solid fill for those who asked for less transparency. */
object HLSurfaceOpacity {
    enum class Resolution { opaque, glass }

    fun resolve(reduceTransparency: Boolean): Resolution = if (reduceTransparency) Resolution.opaque else Resolution.glass
}

/** A translucent bar surface with its solid stand-in. */
@Composable
fun Modifier.hlMaterialBackground(solidFallback: Color = HLColor.backgroundEleva): Modifier = background(
    when (HLSurfaceOpacity.resolve(LocalAccessibilityReduceTransparency.current)) {
        HLSurfaceOpacity.Resolution.opaque -> solidFallback
        // .ultraThinMaterial over the page: the page's own surface shows through most of it.
        HLSurfaceOpacity.Resolution.glass -> solidFallback.opacity(0.85)
    },
)

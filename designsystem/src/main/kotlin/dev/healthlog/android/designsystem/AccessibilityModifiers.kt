package dev.healthlog.android.designsystem

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

// omitted: HLMaterialBackground, resolved: a view behind the content there, the modifier hlMaterialBackground here
// omitted: withHLAnimation: Compose animates the value that moves, not a block that changes it; the spec comes from hlAnimation

/** Whether what is composed here is the label of a control. */
internal val LocalIsLabel = compositionLocalOf { false }

/**
 * `.accessibilityElement(children: .combine)` for a block that also stands in
 * buttons. A control speaks as one: a block in it that joined its own words
 * would be a second element, and the control one without a name.
 */
@Composable
internal fun Modifier.hlCombinedChildren(): Modifier = if (LocalIsLabel.current) this else semantics(mergeDescendants = true) {}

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

/**
 * A translucent bar surface with its solid stand-in. What lies behind it is
 * blurred, so it never reads through the words on it; where that cannot be
 * done the surface is solid.
 */
@Composable
fun Modifier.hlMaterialBackground(solidFallback: Color = HLColor.backgroundEleva): Modifier {
    val state = LocalHLGlassState.current
    val isSolid = HLSurfaceOpacity.resolve(LocalAccessibilityReduceTransparency.current) == HLSurfaceOpacity.Resolution.opaque
    if (state == null || isSolid || !HazeBlurDefaults.isBlurEnabledByDefault()) return background(solidFallback)
    HLGlassAudit.Marks(state, asSource = false)
    val style = remember(solidFallback) {
        HazeBlurStyle {
            blurRadius(24.dp)
            noiseFactor(0f)
            backgroundColor(solidFallback)
            // `.regularMaterial`: most of it is its own colour.
            colorEffects(listOf(HazeColorEffect.tint(solidFallback.copy(alpha = 0.7f))))
        }
    }
    return hazeBlur(HazeInput.Sources(state), style)
}

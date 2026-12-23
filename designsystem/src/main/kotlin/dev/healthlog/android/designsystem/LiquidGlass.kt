package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * What glass looks through. iOS finds the pixels behind a glass view itself;
 * here the content says that it can be looked through ([hlGlassSource]) and
 * the control above it reads this. Null where a control has nothing but the
 * page's own colour behind it, for example inside the scrolling content.
 */
internal val LocalHLGlassState = compositionLocalOf<HazeState?> { null }

/** A layer of content with glass controls above it. */
@Composable
fun HLGlassScope(content: @Composable () -> Unit) {
    val state = rememberHazeState()
    CompositionLocalProvider(LocalHLGlassState provides state, content = content)
}

/** The layer around it when there is one: a control and the bar of its page both look through at the same content. */
@Composable
internal fun HLSharedGlassScope(content: @Composable () -> Unit) = if (LocalHLGlassState.current == null) HLGlassScope(content) else content()

/** Marks content that glass above it shows. Glass inside the same content cannot look at it. */
@Composable
internal fun Modifier.hlGlassSource(): Modifier = LocalHLGlassState.current?.let { hazeSource(it) } ?: this

/** Glass behind a surface of [cornerRadius], or [fallback] where transparency is reduced. */
@Composable
fun Modifier.hlGlassBackground(cornerRadius: Dp = HLRadius.card, fallback: Color = HLColor.surface): Modifier =
    hlGlassEffect(cornerRadius, fallback = fallback)

/**
 * Glass on a floating control, a capsule unless a [cornerRadius] is named.
 * [interactionSource] makes it answer a touch, `.interactive()`; only for
 * controls that are tapped. Devices without the effect (below Android 13) get
 * Haze's own simpler drawing.
 */
@Composable
fun Modifier.hlGlassEffect(
    cornerRadius: Dp = Dp.Infinity,
    interactionSource: InteractionSource? = null,
    fallback: Color = HLColor.backgroundEleva,
): Modifier {
    val isCapsule = cornerRadius == Dp.Infinity
    val shape = if (isCapsule) Capsule else RoundedRectangle(cornerRadius)
    if (HLSurfaceOpacity.resolve(LocalAccessibilityReduceTransparency.current) == HLSurfaceOpacity.Resolution.opaque) return background(fallback, shape)
    val state = LocalHLGlassState.current ?: return hlGlassOnPage(shape)
    val dark = HLAppearance.colorScheme == ColorScheme.dark
    val style = remember(cornerRadius, dark) {
        GlassStyle.regular.then {
            shape(if (isCapsule) ContinuousRoundedCornerShape(percent = 50) else ContinuousRoundedCornerShape(cornerRadius))
            // Measured on pictures of the iPhone: in the dark the glass is lighter than the page, and its outline is fine.
            if (dark) tint(Color.White.copy(alpha = 0.15f))
            edgeOutline(Color.Black.copy(alpha = GlassEdge.side(dark)), GlassEdge.width, topAndBottomStrength = GlassEdge.top(dark) / GlassEdge.side(dark))
        }
    }
    return hazeGlass(input = HazeInput.Backdrop(state), style = style, interactionSource = interactionSource)
}

/** The dark hairline around glass, as the iPhone draws it: fine at the top and the bottom, clearer at the sides. */
private object GlassEdge {
    val width: Dp = 0.7.dp

    fun side(dark: Boolean): Float = if (dark) 0.75f else 0.31f
    fun top(dark: Boolean): Float = if (dark) 0.25f else 0.07f
}

/**
 * Glass over nothing but the colour of the page: what it shows is that colour,
 * a little lighter, with the thin rim that glass has. Drawn, not rendered.
 */
@Composable
private fun Modifier.hlGlassOnPage(shape: Shape): Modifier {
    val dark = HLAppearance.colorScheme == ColorScheme.dark
    // Solid, so the shadow below does not show through.
    val fill = Color.White.opacity(if (dark) 0.13 else 0.46).compositeOver(HLSurface.primary)
    val light = Color.White.opacity(if (dark) 0.28 else 0.9)
    return this
        .then(if (dark) Modifier else Modifier.hlShadow(ShadowToken(Color.Black.opacity(0.025), radius = 6.dp, x = 0.dp, y = 2.dp), shape))
        .background(fill, shape)
        .drawBehind {
            val inset = GlassEdge.width.toPx()
            val inner = shape.createOutline(Size(size.width - inset * 2, size.height - inset * 2), layoutDirection, this)
            // Light along the upper and the lower edge.
            val rim = Brush.verticalGradient(0f to light, 0.2f to light.opacity(0.0), 0.8f to light.opacity(0.0), 1f to light)
            translate(inset, inset) { drawOutline(inner, rim, style = Stroke(1.dp.toPx())) }
            val top = Color.Black.opacity(GlassEdge.top(dark))
            val side = Color.Black.opacity(GlassEdge.side(dark))
            val edge = Brush.verticalGradient(0f to top, 0.35f to side, 0.65f to side, 1f to top)
            drawOutline(shape.createOutline(size, layoutDirection, this), edge, style = Stroke(GlassEdge.width.toPx()))
        }
}

// omitted: hlScrollEdgeSoft: changes nothing on iOS either
// omitted: hlGlassButtonStyle: no page of the proof uses it
// omitted: HLGlassEffect, apply, buttonStyled, Variant, regular, interactive: hlGlassEffect decides in place, with interactionSource for the interactive one
// omitted: HLGlassEffectContainer, spacing, content: the one group that uses it is a single surface here (HLHeaderActionGroup)

/** The measures of [HlBottomBar]. */
object HLBottomBarMetrics {
    /** The page margin, so the bar's buttons line up with the cards. */
    val horizontalInset: Dp = HLLayout.pageMargin
    val verticalInset: Dp = HLSpace.sm
}

/**
 * `.hlBottomBar { }`: content with a bar pinned under it (buttons, an input
 * line). The content scrolls behind the bar and fades into the page there,
 * which is the soft scroll edge iOS draws. [content] gets the room the bar
 * takes, to leave it free below its last element.
 */
@Composable
fun HlBottomBar(bar: @Composable ColumnScope.() -> Unit, modifier: Modifier = Modifier, content: @Composable (barHeight: Dp) -> Unit) {
    val density = LocalDensity.current
    var height by remember { mutableStateOf(0.dp) }
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        content(height)
        val page = HLSurface.primary
        Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { height = with(density) { it.height.toDp() } }
                .drawBehind {
                    // Clear at the top, the page's colour from the first control on.
                    drawRect(Brush.verticalGradient(0f to page.opacity(0.0), 0.35f to page.opacity(0.9), 1f to page))
                }
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = HLBottomBarMetrics.horizontalInset, vertical = HLBottomBarMetrics.verticalInset),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = bar,
        )
    }
}

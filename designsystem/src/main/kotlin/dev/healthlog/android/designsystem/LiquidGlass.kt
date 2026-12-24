package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.util.Collections
import java.util.WeakHashMap

/**
 * What glass looks through. iOS finds the pixels behind a glass view itself;
 * here the content says that it can be looked through ([hlGlassSource]) and
 * the control above it reads this. Null where a control has nothing but the
 * page's own colour behind it, for example inside the scrolling content.
 */
internal val LocalHLGlassState = compositionLocalOf<HazeState?> { null }

/**
 * Whether the window blurs what lies behind a bar: from Android 12 on. A
 * capture says no, because its renderer leaves the effect out and would show
 * the page sharp through every bar. It then shows what Android 9 to 11 show.
 */
val LocalHLDrawsBlur = staticCompositionLocalOf { HazeBlurDefaults.isBlurEnabledByDefault() }

/** A layer of content with glass controls above it. */
@Composable
fun HLGlassScope(content: @Composable () -> Unit) {
    val state = rememberHazeState()
    CompositionLocalProvider(LocalHLGlassState provides state, content = content)
}

/** The layer around it when there is one: a control and the bar of its page both look through at the same content. */
@Composable
internal fun HLSharedGlassScope(content: @Composable () -> Unit) = if (LocalHLGlassState.current == null) HLGlassScope(content) else content()

/**
 * Marks content that glass above it shows. Glass inside the same content cannot
 * look at it, so whoever marks content gives it a layer of its own ([HLGlassContent]).
 */
@Composable
fun Modifier.hlGlassSource(): Modifier {
    val state = LocalHLGlassState.current ?: return this
    HLGlassAudit.Marks(state, asSource = true)
    return hazeSource(state)
}

/** What a page or a sheet shows below its bar. The frame of the page marks it, not the page: a screen cannot forget it. */
@Composable
internal fun HLGlassContent(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxSize().hlGlassSource().hlScreenBackground()) { HLGlassScope(content) }

/**
 * Which layers have glass above them and nothing marked below. Such a control
 * draws nothing at all, and a picture is easily looked past; a capture fails.
 */
object HLGlassAudit {
    private class Layer {
        var sources = 0
        var controls = 0
    }

    private val layers = Collections.synchronizedMap(WeakHashMap<HazeState, Layer>())

    /** How many layers there are now whose glass looks at nothing. */
    fun blind(): Int = synchronized(layers) { layers.values.count { it.controls > 0 && it.sources == 0 } }

    @Composable
    internal fun Marks(state: HazeState, asSource: Boolean) = DisposableEffect(state, asSource) {
        val layer = synchronized(layers) { layers.getOrPut(state) { Layer() } }
        if (asSource) layer.sources += 1 else layer.controls += 1
        onDispose { if (asSource) layer.sources -= 1 else layer.controls -= 1 }
    }
}

/** What glass looks like over the page when it cannot look through: read off the tab bar in the pictures of the iPhone. */
internal val hlGlassSolid: Color get() = if (HLAppearance.colorScheme == ColorScheme.dark) Color(hex = 0x35363A) else Color(hex = 0xF9F7F3)

/** Glass behind a surface of [cornerRadius], or [fallback] where transparency is reduced. */
@Composable
fun Modifier.hlGlassBackground(cornerRadius: Dp = HLRadius.card, fallback: Color = HLColor.surface): Modifier =
    hlGlassEffect(cornerRadius, fallback = fallback)

/**
 * Glass on a floating control, a capsule unless a [cornerRadius] is named.
 * [interactionSource] makes it answer a touch, `.interactive()`; only for
 * controls that are tapped. Android 12 gets Haze's own simpler drawing; where
 * nothing can be blurred the control is solid, in the colour glass has over the
 * page.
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
    HLGlassAudit.Marks(state, asSource = false)
    if (!LocalHLDrawsBlur.current) return hlGlassOnPage(shape)
    val dark = HLAppearance.colorScheme == ColorScheme.dark
    val page = HLSurface.primary
    val style = remember(cornerRadius, dark, page) {
        GlassStyle.regular.then {
            shape(if (isCapsule) ContinuousRoundedCornerShape(percent = 50) else ContinuousRoundedCornerShape(cornerRadius))
            // Haze lets a third of the sharp picture through a low control. The iPhone shows no letter through its bars.
            optics { copy(depth = OpticalSizeValue.Fixed(1f)) }
            // Where nothing is drawn behind it, above the first card of a sheet, it shows the page and not a grey of its own.
            backgroundColor(page)
            // Measured on pictures of the iPhone: glass is the page behind it, a little lighter, with one colour from
            // end to end. What Haze does to contrast and light on its own would be on top of that.
            tint(Color.White.copy(alpha = if (dark) 0.13f else 0.5f))
            contrast(0f)
            whitePoint(0f)
            chromaMultiplier(1f)
            ambientResponse(0f)
            specularIntensity(0f)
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
 * Glass over nothing but the colour of the page, and glass on a device that
 * cannot blur: it shows that colour, a little lighter, with the thin rim that
 * glass has. Drawn, not rendered.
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
// omitted: spacing, content: the one group that uses it is a single surface here (HLHeaderActionGroup)
// inlined: HLGlassEffectContainer: the one group that uses it is a single surface here (HLHeaderActionGroup)

/** An edge of the page that a bar stands at. */
internal enum class HLScrollEdge {
    top,
    bottom,
    ;

    companion object {
        /** How strong the edge is at the top of a page, [at] a share of its height: whole behind the words of the bar, down to [solid], and gone at its lower end. */
        fun intensity(at: Float, solid: Float): Float = 1f - EaseIn.transform(((at - solid) / (1f - solid)).coerceIn(0f, 1f))
    }
}

/**
 * The soft scroll edge the system draws under a bar: what scrolls there loses
 * its outline towards the edge and keeps its brightness. Where the device
 * cannot blur (below Android 12), or somebody asked for less transparency, the
 * bar is the colour of the page over [solid] of its height, so no line is ever
 * read through the words of the bar.
 */
@Composable
internal fun Modifier.hlScrollEdge(edge: HLScrollEdge, solid: Float, page: Color = HLSurface.primary): Modifier {
    val state = LocalHLGlassState.current
    val isGlass = HLSurfaceOpacity.resolve(LocalAccessibilityReduceTransparency.current) == HLSurfaceOpacity.Resolution.glass
    if (state != null) HLGlassAudit.Marks(state, asSource = false)
    if (state == null || !isGlass || !LocalHLDrawsBlur.current) {
        return drawBehind {
            val clear = page.opacity(0.0)
            drawRect(if (edge == HLScrollEdge.top) Brush.verticalGradient(0f to page, solid to page, 1f to clear) else Brush.verticalGradient(0f to clear, 1f - solid to page, 1f to page))
        }
    }
    val style = remember(edge, page, solid) {
        HazeBlurStyle {
            blurRadius(HLScrollEdgeMetrics.radius)
            noiseFactor(0f)
            backgroundColor(page)
            colorEffects(listOf(HazeColorEffect.tint(page.copy(alpha = HLScrollEdgeMetrics.veil))))
            progressive(
                when (edge) {
                    // A line under the title must not be read through it, so the blur keeps its strength that far down.
                    HLScrollEdge.top -> HazeProgressive.verticalGradient(easing = { 1f - HLScrollEdge.intensity(it, solid) }, startIntensity = 1f, endIntensity = 0f)
                    HLScrollEdge.bottom -> HazeProgressive.verticalGradient(easing = EaseOut, startIntensity = 0f, endIntensity = 1f)
                },
            )
        }
    }
    return hazeBlur(HazeInput.Sources(state), style)
}

/** Read off the upper edge of the start page in the pictures of the iPhone: a heavy headline is a shadow there, its card is as light as before. */
private object HLScrollEdgeMetrics {
    val radius: Dp = 14.dp
    const val veil = 0.35f
}

/** The measures of [HlBottomBar]. */
object HLBottomBarMetrics {
    /** The page margin, so the bar's buttons line up with the cards. */
    val horizontalInset: Dp = HLLayout.pageMargin
    val verticalInset: Dp = HLSpace.sm

    /** How far above the bar the page begins to fade. */
    internal val edge: Dp = HLSpace.lg
}

/**
 * `.hlBottomBar { }`: content with a bar pinned under it (buttons, an input
 * line). The content loses its outline above the bar, the soft scroll edge iOS
 * draws there. Behind the buttons stands the colour of the [page]: a button in
 * an outline has no surface of its own and the filled one lets a tenth of what
 * is behind it through, so on a consent the text of the page would stand in
 * the words of the buttons wherever a phone blurs less than an iPhone.
 * [content] gets the room the bar takes, to leave it free below its last
 * element.
 */
@Composable
fun HlBottomBar(
    bar: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    page: Color = HLSurface.primary,
    /** The bar of a page that stands in a centred column ([HLOnboardingPage]): its buttons keep the edges of the content above them. */
    columnWidth: Dp = Dp.Unspecified,
    content: @Composable (barHeight: Dp) -> Unit,
) = HLGlassScope {
    val density = LocalDensity.current
    // On a page of a tab, the bar of the tabs.
    val below = LocalSafeAreaInsets.current.calculateBottomPadding()
    var height by remember { mutableStateOf(0.dp) }
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().hlGlassSource().background(page)) {
            CompositionLocalProvider(LocalHLGlassState provides null) { content(height) }
        }
        Column(Modifier.fillMaxWidth()) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(HLBottomBarMetrics.edge)
                    .hlScrollEdge(HLScrollEdge.bottom, solid = 0f, page = page)
                    .background(Brush.verticalGradient(listOf(page.opacity(0.0), page))),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { height = with(density) { it.height.toDp() } }
                    .background(page)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).union(WindowInsets(bottom = below)))
                    .wrapContentWidth()
                    .widthIn(max = columnWidth)
                    .fillMaxWidth()
                    .padding(horizontal = HLBottomBarMetrics.horizontalInset, vertical = HLBottomBarMetrics.verticalInset),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = bar,
            )
        }
    }
}

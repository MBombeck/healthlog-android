package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The rules of the one band of score rings, without a view. */
object HLScoreRingBandLayout {
    /** The rings of a row that was never changed by hand. */
    const val standardCount = 3

    /** The share of the next tile that shows at the edge of a scrolling line. */
    const val peek = 0.3f

    /** How the line stands at a width: the width of each tile's place, whether it scrolls, and the whole tiles in view. */
    data class Arrangement(val tileWidth: Dp, val scrolls: Boolean, val inView: Int)

    /**
     * The line for [count] tiles in a band [width] wide.
     *
     * [minimum] is the narrowest a tile gets before the line scrolls (only from
     * the fourth tile on), [maximum] the widest it grows. [bleed] is how far a
     * scrolling line runs past the band's edges. No place is narrower than
     * [narrowest], the ring itself. Unmeasured (0) up to three tiles stand at
     * [minimum], more scroll with three in view.
     */
    fun arrangement(
        width: Dp,
        count: Int,
        minimum: Dp = HLTileRole.ring.minimumWidth,
        maximum: Dp = HLLayout.tileMaxWidth,
        spacing: Dp = HLSpace.sm,
        bleed: Dp = HLLayout.pageMargin,
        narrowest: Dp = 0.dp,
    ): Arrangement {
        val ceiling = maxOf(minimum, maximum)
        if (count <= 0) return Arrangement(minimum, scrolls = false, inView = 0)
        if (width <= 0.dp || !width.value.isFinite()) {
            val scrolls = count > standardCount
            return Arrangement(minimum, scrolls, if (scrolls) standardCount else count)
        }
        val share = (width - spacing * (count - 1)) / count
        if (count <= standardCount || share >= minimum) return Arrangement(maxOf(narrowest, minOf(ceiling, share)), scrolls = false, inView = count)
        // As many whole tiles as stand at the minimum, never fewer than the standard three.
        val whole = (count - 1 downTo 1).firstOrNull { scrollPlace(width, it, spacing, bleed) >= minimum } ?: 1
        val inView = minOf(count - 1, maxOf(standardCount, whole))
        return Arrangement(maxOf(narrowest, minOf(ceiling, scrollPlace(width, inView, spacing, bleed))), scrolls = true, inView)
    }

    /** The width of a scrolling line's place with [inView] whole tiles and [peek] of the next one in a band [width] wide. */
    fun scrollPlace(width: Dp, inView: Int, spacing: Dp = HLSpace.sm, bleed: Dp = HLLayout.pageMargin): Dp {
        val places = maxOf(1, inView)
        return (width + bleed - spacing * places) / (places + peek)
    }
}

/**
 * The one band of score rings: the score row of the start page and the one at
 * the head of Insights are this band with their own tile. Always one line. Up
 * to three rings stand whole and share it; from a fourth ring the person chose
 * it holds them all where each has its minimum, else it scrolls sideways with
 * at least three in view and a part of the next one cut at the edge. The ring
 * inside keeps its size at every width, the place around it grows.
 *
 * @param bleed how far a scrolling line runs past the band's edges
 * @param narrowestTile the ring's side, so no place is narrower than it
 * @param id `Identifiable` on iOS
 */
@Composable
fun <Element> HLScoreRingBand(
    data: List<Element>,
    id: (Element) -> Any,
    modifier: Modifier = Modifier,
    minimumTileWidth: Dp = HLTileRole.ring.minimumWidth,
    maximumTileWidth: Dp = HLLayout.tileMaxWidth,
    spacing: Dp = HLSpace.sm,
    bleed: Dp = HLLayout.pageMargin,
    narrowestTile: Dp = 0.dp,
    tile: @Composable (Element) -> Unit,
) = BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
    val layout = HLScoreRingBandLayout.arrangement(maxWidth, data.size, minimumTileWidth, maximumTileWidth, spacing, bleed, narrowestTile)
    val line = @Composable { lineModifier: Modifier ->
        // Every tile as tall as the tallest, its content from the top.
        Row(lineModifier.height(IntrinsicSize.Max), Arrangement.spacedBy(spacing), Alignment.Top) {
            for (element in data) key(id(element)) { Box(Modifier.width(layout.tileWidth).fillMaxHeight(), Alignment.TopCenter) { tile(element) } }
        }
    }
    if (layout.scrolls) {
        val scroll = rememberScrollState()
        // The first tile starts at the band's edge, the cut one shows across the margin.
        line(Modifier.bleeding(bleed).horizontalScroll(scroll, flingBehavior = rememberTileSnap(scroll, layout.tileWidth + spacing)).padding(horizontal = bleed))
    } else {
        line(Modifier)
    }
}

/** `.padding(.horizontal, -bleed)`: wider than its place by [bleed] on either side. */
private fun Modifier.bleeding(bleed: Dp): Modifier = layout { measurable, constraints ->
    val past = bleed.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * past, maxWidth = constraints.maxWidth + 2 * past))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-past, 0) }
}

/** `.scrollTargetBehavior(.viewAligned)`: a swipe settles on a tile, never between two. */
@Composable
private fun rememberTileSnap(scroll: ScrollState, stride: Dp): FlingBehavior {
    val step = with(LocalDensity.current) { stride.toPx() }
    val provider = remember(scroll, step) {
        object : SnapLayoutInfoProvider {
            override fun calculateSnapOffset(velocity: Float): Float {
                val place = scroll.value / step
                val target = when {
                    velocity > 0 -> kotlin.math.ceil(place)
                    velocity < 0 -> kotlin.math.floor(place)
                    else -> place.roundToInt().toFloat()
                }
                // The last tiles rest at the end of the line, which is no whole step.
                return (target * step).coerceIn(0f, scroll.maxValue.toFloat()) - scroll.value
            }
        }
    }
    return rememberSnapFlingBehavior(provider)
}

// omitted: width: BoxWithConstraints knows it before the first frame, so there is no unmeasured line

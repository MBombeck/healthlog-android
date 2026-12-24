package dev.healthlog.android.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/** The soft edges of a horizontal strip that scrolls: a chip cut by the edge of the screen reads as "more this way" instead of as a mistake. */
object HLEdgeFade {
    /** How long the fade is at each end: the page margin, so a strip that rests at its start shows its first chip unfaded. */
    val length: Dp = HLLayout.pageMargin

    /** Which ends of a strip are cut: the leading one once it has scrolled, the trailing one while content lies beyond the visible width. */
    fun cutEnds(offset: Float, visible: Float, content: Float): Pair<Boolean, Boolean> = (offset > 0.5f) to (offset + visible < content - 0.5f)
}

/** `.hlEdgeFade(…)`: fades a strip out at the ends that are cut. It stands before the scrolling, so the content moves under it. */
fun Modifier.hlEdgeFade(length: Dp = HLEdgeFade.length, leading: Boolean = true, trailing: Boolean = true): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = length.toPx()
        // The mask: clear at the outer edges, opaque in between.
        if (leading) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade), blendMode = BlendMode.DstIn)
        if (trailing) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width), blendMode = BlendMode.DstIn)
    }
// inlined: mask: hlEdgeFade

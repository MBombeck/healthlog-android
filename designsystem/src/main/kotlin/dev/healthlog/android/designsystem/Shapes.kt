package dev.healthlog.android.designsystem

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * `RoundedRectangle(cornerRadius:style: .continuous)`: the corner starts before
 * its radius and bends in slowly. The factors are those of the path SwiftUI
 * itself reports; where a side is too short for the full run-in, the two
 * outer control points move up, per axis, as there.
 */
data class RoundedRectangle(val cornerRadius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = continuous(size, density, cornerRadius, cornerRadius)
}

/** `UnevenRoundedRectangle` with one radius for the two upper corners and one for the two lower ones. */
data class UnevenRoundedRectangle(val top: Dp, val bottom: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = continuous(size, density, top, bottom)
}

private fun continuous(size: Size, density: Density, top: Dp, bottom: Dp): Outline {
    val limit = min(size.width, size.height) / 2
    val upper = min(with(density) { top.toPx() }, limit)
    val lower = min(with(density) { bottom.toPx() }, limit)
    if (upper <= 0f && lower <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
    val w = size.width
    val h = size.height
    return Outline.Generic(
        Path().apply {
            val x = RunIn(upper, w / 2)
            val y = RunIn(upper, h / 2)
            val lowerX = RunIn(lower, w / 2)
            val lowerY = RunIn(lower, h / 2)
            moveTo(w, y.start)
            lineTo(w, h - lowerY.start)
            corner(lower, lowerX, lowerY, { w - it }, { h - it }, fromSide = true)
            lineTo(lowerX.start, h)
            corner(lower, lowerX, lowerY, { it }, { h - it }, fromSide = false)
            lineTo(0f, y.start)
            corner(upper, x, y, { it }, { it }, fromSide = true)
            lineTo(w - x.start, 0f)
            corner(upper, x, y, { w - it }, { it }, fromSide = false)
            close()
        },
    )
}

/** Where the curve leaves the straight side, and its two outer control points, from the corner. Without a radius all of it is the corner. */
private class RunIn(r: Float, half: Float) {
    private val room = if (r <= 0f) 0f else ((half / r - 1) / 0.52866f).coerceIn(0f, 1f)
    val start = r * (1 + 0.52866f * room)
    val first = r * (0.96f + 0.12849f * room)
    val second = r * (0.82f + 0.048407f * room)
}

/** One corner. [px] and [py] turn a distance from the corner into a place; [fromSide] starts on the vertical side. */
private fun Path.corner(r: Float, x: RunIn, y: RunIn, px: (Float) -> Float, py: (Float) -> Float, fromSide: Boolean) {
    val near = r * 0.0749114f
    val far = r * 0.631494f
    val inner = r * 0.16906f
    val outer = r * 0.372824f
    if (fromSide) {
        cubicTo(px(0f), py(y.first), px(0f), py(y.second), px(near), py(far))
        cubicTo(px(inner), py(outer), px(outer), py(inner), px(far), py(near))
        cubicTo(px(x.second), py(0f), px(x.first), py(0f), px(x.start), py(0f))
    } else {
        cubicTo(px(x.first), py(0f), px(x.second), py(0f), px(far), py(near))
        cubicTo(px(outer), py(inner), px(inner), py(outer), px(near), py(far))
        cubicTo(px(0f), py(y.second), px(0f), py(y.first), px(0f), py(y.start))
    }
}

/** `Capsule()`: its ends are continuous as well, so they are a little squarer than half circles. */
val Capsule: Shape = RoundedRectangle(cornerRadius = 10_000.dp)

/** `Circle()` */
val Circle: Shape = CircleShape

/** `.overlay { shape.strokeBorder(color, lineWidth:) }`: a line inside the edge of the shape, over the content. */
fun Modifier.strokeBorder(color: Color, lineWidth: Dp, shape: Shape): Modifier = strokeBorder({ color }, lineWidth, shape)

/** The same for a gradient. */
fun Modifier.strokeBorder(brush: Brush, lineWidth: Dp, shape: Shape): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    val stroke = Stroke(width = lineWidth.toPx() * 2)
    onDrawWithContent {
        drawContent()
        clipPath(path) { drawPath(path, brush, style = stroke) }
    }
}

/** `background(_:in:)` for a colour that changes while it is drawn. */
fun Modifier.background(color: () -> Color, shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind { drawOutline(outline, color()) }
}

/** The same for a colour that changes while it is drawn. */
fun Modifier.strokeBorder(color: () -> Color, lineWidth: Dp, shape: Shape): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    // Twice the width, and the outer half cut away.
    val stroke = Stroke(width = lineWidth.toPx() * 2)
    onDrawWithContent {
        drawContent()
        clipPath(path) { drawPath(path, color(), style = stroke) }
    }
}

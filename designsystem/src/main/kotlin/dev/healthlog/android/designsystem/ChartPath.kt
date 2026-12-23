package dev.healthlog.android.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * `LineMark` with `.interpolationMethod(.monotone)`: a cubic through every
 * point that never swings past one, so no value appears that was not measured.
 * The points run from left to right.
 */
fun monotonePath(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    if (points.size == 2) lineTo(points[1].x, points[1].y)
    if (points.size < 3) return@apply
    val slopes = tangents(points)
    for (i in 0 until points.lastIndex) {
        val (from, to) = points[i] to points[i + 1]
        val third = (to.x - from.x) / 3
        cubicTo(from.x + third, from.y + third * slopes[i], to.x - third, to.y - third * slopes[i + 1], to.x, to.y)
    }
}

/** The slope at every point after Steffen: flat at a turn, and never steeper than the flatter side allows. */
private fun tangents(points: List<Offset>): FloatArray {
    val last = points.lastIndex
    val widths = FloatArray(last) { points[it + 1].x - points[it].x }
    val secants = FloatArray(last) { if (widths[it] > 0) (points[it + 1].y - points[it].y) / widths[it] else 0f }
    val slopes = FloatArray(points.size)
    for (i in 1 until last) {
        val before = secants[i - 1]
        val after = secants[i]
        val total = widths[i - 1] + widths[i]
        val mean = if (total > 0) (before * widths[i] + after * widths[i - 1]) / total else 0f
        slopes[i] = (sign(before) + sign(after)) * min(min(abs(before), abs(after)), 0.5f * abs(mean))
    }
    slopes[0] = (3 * secants[0] - slopes[1]) / 2
    slopes[last] = (3 * secants[last - 1] - slopes[last - 1]) / 2
    return slopes
}

package dev.healthlog.android.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** `.controlSize(_:)` of a spinner, with the side iOS gives it. */
enum class ControlSize(internal val spinner: Dp) { small(14.dp), regular(20.dp), large(37.dp) }

/** `ProgressView()`: eight spokes, the brightest one going round once a second. */
@Composable
fun ProgressView(modifier: Modifier = Modifier, controlSize: ControlSize = ControlSize.regular, tint: Color = SystemColor.secondaryLabel) {
    val turn by rememberInfiniteTransition(label = "spinner").animateFloat(
        initialValue = 0f,
        targetValue = SPOKES.toFloat(),
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
        label = "spinner",
    )
    Canvas(modifier.size(controlSize.spinner).progressSemantics()) {
        val length = size.width * 0.27f
        val width = size.width * 0.11f
        for (spoke in 0 until SPOKES) {
            // How long ago the bright spoke was here.
            val age = (turn.toInt() - spoke + SPOKES) % SPOKES
            rotate(360f / SPOKES * spoke) {
                drawRoundRect(
                    color = tint.opacity(1f - 0.8f * age / (SPOKES - 1)),
                    topLeft = Offset(center.x - width / 2, 0f),
                    size = Size(width, length),
                    cornerRadius = CornerRadius(width / 2),
                )
            }
        }
    }
}

private const val SPOKES = 8

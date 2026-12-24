package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** `ProgressView()`: eight spokes, the brightest one going round once a second, also with animations turned off, as on iOS. */
@Composable
fun ProgressView(modifier: Modifier = Modifier, controlSize: ControlSize = ControlSize.regular, tint: Color = SystemColor.secondaryLabel) {
    var bright by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameMillis { bright = (it * SPOKES / 1000 % SPOKES).toInt() } }
    Canvas(modifier.size(controlSize.spinner).progressSemantics()) {
        val length = size.width * 0.27f
        val width = size.width * 0.11f
        for (spoke in 0 until SPOKES) {
            // How long ago the bright spoke was here.
            val age = (bright - spoke + SPOKES) % SPOKES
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

/** `ProgressView(value:)` in the linear style: a line that fills. */
@Composable
fun ProgressView(value: Double, modifier: Modifier = Modifier, tint: Color = HLAccent.userBrandTint) {
    val shown by animateFloatAsState(value.coerceIn(0.0, 1.0).toFloat(), hlAnimation(HLMotion.progress()), label = "progress")
    Canvas(modifier.fillMaxWidth().height(6.dp).progressSemantics(value.toFloat())) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(SystemColor.tertiarySystemFill, cornerRadius = round)
        drawRoundRect(tint, size = Size(size.width * shown, size.height), cornerRadius = round)
    }
}

private const val SPOKES = 8

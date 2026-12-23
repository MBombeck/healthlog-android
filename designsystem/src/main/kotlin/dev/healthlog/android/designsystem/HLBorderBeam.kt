package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * `.hlBorderBeam(trigger:cornerRadius:lineWidth:tint:)`: a light that runs once
 * around the edge of a card when [trigger] changes, silver for a dose taken,
 * dark orange for one skipped. With animations turned off the whole edge
 * lights up softly and fades.
 */
@Composable
fun Modifier.hlBorderBeam(trigger: Int, cornerRadius: Dp, lineWidth: Dp = 2.dp, tint: Color = Color.White): Modifier {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val sweep = remember { Animatable(0f) }
    val opacity = remember { Animatable(0f) }
    OnChange(trigger) { _, _ ->
        opacity.snapTo(0f)
        if (reduceMotion) {
            withContext(RunsWithoutMotion) {
                opacity.animateTo(1f, tween(180, easing = EaseOut))
                opacity.animateTo(0f, tween(450, delayMillis = 170, easing = EaseIn))
            }
            return@OnChange
        }
        sweep.snapTo(0f)
        coroutineScope {
            launch { sweep.animateTo(1f, tween(1800, easing = EaseInOut)) }
            launch {
                opacity.animateTo(1f, tween(120, easing = EaseOut))
                opacity.animateTo(0f, tween(300, delayMillis = 1380, easing = EaseIn))
            }
        }
    }
    val shape = RoundedRectangle(cornerRadius)
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val stroke = Stroke(lineWidth.toPx() * 2)
        val glow = Stroke((lineWidth + 6.dp).toPx() * 2)
        onDrawWithContent {
            drawContent()
            val visible = opacity.value
            if (visible <= 0f) return@onDrawWithContent
            clipPath(path) {
                if (reduceMotion) {
                    drawPath(path, tint, visible * 0.7f, stroke)
                } else {
                    // The gradient turns under the line, so the line stays where it is.
                    val comet = Comet(tint, sweep.value * 360)
                    drawPath(path, comet, visible, stroke)
                    drawPath(path, comet, visible * 0.2f, glow)
                }
            }
        }
    }
}

/** The tail of a comet around the middle: nothing, faint, the bright head, nothing. */
private class Comet(private val tint: Color, private val angle: Float) : ShaderBrush() {
    override fun createShader(size: Size): Shader = SweepGradientShader(
        center = size.center,
        colors = listOf(tint.opacity(0.0), tint.opacity(0.0), tint.opacity(0.85), tint, tint.opacity(0.0)),
        colorStops = listOf(0f, 0.55f, 0.92f, 0.97f, 1f),
    ).also { shader ->
        // Android's gradient starts at three o'clock, as SwiftUI's does.
        shader.setLocalMatrix(android.graphics.Matrix().apply { setRotate(angle, size.width / 2, size.height / 2) })
    }
}

// omitted: HLBorderBeam: the modifier hlBorderBeam holds its state itself

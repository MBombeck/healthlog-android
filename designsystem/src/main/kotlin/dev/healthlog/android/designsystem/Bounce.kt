package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale

/** `.symbolEffect(.bounce, value:)` for a symbol that appears with what it stands for: it jumps up once and settles. Never where animations are turned off. */
@Composable
fun Modifier.hlBounces(): Modifier {
    if (LocalAccessibilityReduceMotion.current) return this
    val scale = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        scale.animateTo(UnmeasuredMotion.bounceScale, UnmeasuredMotion.bounceUp())
        scale.animateTo(1f, UnmeasuredMotion.bounceDown())
    }
    return drawnAt { scale.value }
}

/** Larger or smaller in the picture alone. A layer would also move the baseline, and with it the line of text the symbol stands in. */
internal fun Modifier.drawnAt(size: () -> Float): Modifier = drawWithContent { scale(size()) { this@drawWithContent.drawContent() } }

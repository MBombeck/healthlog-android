package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * From 0 to 1, once, when a series or a ring is first seen. Scrolled away and
 * back, or after a turn of the phone, it stands there as it was left. With
 * animations turned off it is 1 from the beginning.
 */
@Composable
internal fun rememberDrawIn(): State<Float> {
    var isDrawn by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val share = remember { Animatable(if (isDrawn || reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        // From here on: who leaves in the middle does not see it begin again.
        isDrawn = true
        share.animateTo(1f, HLMotion.draw())
    }
    return share.asState()
}

/** Shows what is drawn in [marks] from the leading edge up to [share] of the width. What lies past the edges of a plot, as the rim of a point does, is not cut. */
internal fun DrawScope.drawnIn(share: Float, marks: DrawScope.() -> Unit) {
    if (share >= 1f) return marks()
    clipRect(-size.width, -size.height, size.width * share, size.height * 2) { marks() }
}

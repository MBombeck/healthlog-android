package dev.healthlog.android.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.util.lerp

/**
 * `.scrollTransition`: what scrolls in from below comes up out of the tab bar.
 * It follows the finger and runs no animation of its own, so a page that stands
 * still draws nothing.
 */
fun Modifier.hlScrollEntrance(): Modifier = composed {
    if (LocalAccessibilityReduceMotion.current) return@composed Modifier
    val distance = with(LocalDensity.current) { (LocalSafeAreaInsets.current.calculateBottomPadding() + UnmeasuredMotion.scrollEntranceDistance).toPx() }
    var shown by remember { mutableFloatStateOf(1f) }
    onGloballyPositioned {
        shown = ((it.findRootCoordinates().size.height - it.positionInRoot().y) / distance).coerceIn(0f, 1f)
    }.graphicsLayer {
        // Never quite gone: the screen reader leaves out what cannot be seen at all.
        alpha = shown.coerceAtLeast(0.01f)
        scaleX = lerp(UnmeasuredMotion.scrollEntranceScale, 1f, shown)
        scaleY = scaleX
    }
}

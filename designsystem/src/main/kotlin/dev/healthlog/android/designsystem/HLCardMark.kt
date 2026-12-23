package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/** The width of the ring: twice a card outline, so it reads as a mark. */
internal object HLCardMarkMetrics {
    val ringWidth: Dp = HLCardSurface.outlineWidth * 2
}

/**
 * Marks a card for a moment: a ring around it, for the card a link pointed at.
 * Not a selection and not a state, so nothing is read aloud. It fades in and
 * out, at once with animations turned off.
 */
@Composable
fun Modifier.hlCardMark(isMarked: Boolean): Modifier {
    val opacity by animateFloatAsState(if (isMarked) 1f else 0f, hlAnimation(swiftUISmooth()), label = "mark")
    return strokeBorder({ HLText.primary.opacity(opacity) }, HLCardMarkMetrics.ringWidth, RoundedRectangle(HLRadius.card))
}

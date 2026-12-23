package dev.healthlog.android.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/** Card elevation. The ink of the shadow differs between light and dark, its geometry does not. */
object HLShadow {
    val card: ShadowToken get() = ShadowToken(HLColorAssets.ShadowCard.color, radius = 14.dp, x = 0.dp, y = 6.dp)
    val cardLight: ShadowToken get() = ShadowToken(HLColorAssets.ShadowCardLight.color, radius = 10.dp, x = 0.dp, y = 4.dp)
}

data class ShadowToken(val color: Color, val radius: Dp, val x: Dp, val y: Dp)

/**
 * SwiftUI's radius is the deviation of the blur. Skia takes a radius that is
 * 1.73 times that (SkBlurMask), so the token is stretched here and stays the
 * number it is on iOS.
 */
private const val BLUR_RADIUS_PER_DEVIATION = 1.73f

/** [shape] because a shadow here is drawn behind a shape, not behind whatever the view paints. */
fun Modifier.hlShadow(token: ShadowToken, shape: Shape): Modifier = dropShadow(
    shape,
    Shadow(radius = token.radius * BLUR_RADIUS_PER_DEVIATION, color = token.color, offset = DpOffset(token.x, token.y)),
)

package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The window widths every adaptive layout rule is checked at, from the narrowest window to a large tablet across. */
object AdaptiveWidths {
    val all: List<Dp> = listOf(320, 440, 466, 540, 669, 744, 834, 1032, 1133, 1376).map { it.dp }

    /** The window less the page margin on both sides. */
    fun content(width: Dp): Dp = width - 32.dp
}

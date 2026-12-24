package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The window widths every adaptive layout rule is checked at, from the narrowest window to a large tablet across. */
object AdaptiveWidths {
    val all: List<Dp> = listOf(320, 440, 466, 540, 669, 744, 834, 1032, 1133, 1376).map { it.dp }

    /** The window less the page margin on both sides. */
    fun content(width: Dp): Dp = width - 32.dp
}

/** The widths the module grid is checked at: around every border, from a small phone to an external display. */
object ModuleWidths {
    val all: List<Dp> = listOf(
        320, 440, 466, 540, 600, 615, 616, 637, 669, 680, 712, 744, 781, 802, 858, 919,
        931, 932, 951, 967, 968, 1024, 1032, 1133, 1247, 1248, 1344, 1376, 1770,
    ).map { it.dp }
}

package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp

object HLSettingsIconChip {
    /** Side length at the standard text size. */
    val baseSide: Dp = HLLayout.rowIcon

    /** Largest side length the chip grows to: beyond it the chip would take the width the title needs. */
    val maxSide: Dp = HLLayout.rowIcon * 2

    fun side(forScaled: Dp): Dp = forScaled.coerceIn(baseSide, maxSide)
}

/** Tinted rounded square with a symbol at the leading edge of a row. It grows with the text beside it. */
@Composable
fun HLSettingsIconChip(symbol: String, tint: Color, modifier: Modifier = Modifier) {
    val side = HLSettingsIconChip.side(scaledMetric(HLLayout.rowIcon, relativeTo = Font.TextStyle.subheadline))
    val scale = side / HLSettingsIconChip.baseSide
    Box(
        modifier.clearAndSetSemantics {}.size(side).background(tint.opacity(0.18), RoundedRectangle(HLRadius.xs * scale)),
        contentAlignment = Alignment.Center,
    ) { Image(symbol, font = Font.system(HLLayout.rowIconGlyph * scale, Font.Weight.semibold), foregroundStyle = tint) }
}

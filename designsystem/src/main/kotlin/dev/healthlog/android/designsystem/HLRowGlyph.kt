package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp

object HLRowGlyph {
    /** Width of the column for a scaled base value; the same as the chip's. */
    fun columnWidth(forScaled: Dp): Dp = HLSettingsIconChip.side(forScaled)
}

/**
 * A bare symbol at the leading edge of a row, in a column as wide as
 * [HLSettingsIconChip], so every row starts its text in the same place. A null
 * [symbol] keeps the empty column.
 */
@Composable
fun HLRowGlyph(symbol: String?, modifier: Modifier = Modifier, tint: Color = HLText.secondary) {
    val side = HLRowGlyph.columnWidth(scaledMetric(HLLayout.rowIcon, relativeTo = Font.TextStyle.subheadline))
    val scale = side / HLSettingsIconChip.baseSide
    Box(modifier.width(side).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        // The glyph follows the column, and the column already follows the text size.
        if (symbol != null) Image(symbol, font = Font.hlIcon(HLIconSize.rowAction * scale), foregroundStyle = tint) else Box(Modifier.height(side))
    }
}

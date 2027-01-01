package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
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

object HLRowPicture {
    /** Height to width of an upright page. In a row of the least height it still leaves room above and below. */
    const val heightRatio = 4f / 3
}

/**
 * A small picture in the place of a row's symbol, the first page of a document:
 * as wide as the column of [HLRowGlyph] and growing with the text like it. It
 * decorates; the words of the row say what it is. Until the picture is there
 * [symbol] stands in its place, as tall as the picture, so the rows below stay.
 */
@Composable
fun HLRowPicture(image: ImageBitmap?, symbol: String, modifier: Modifier = Modifier) {
    val width = HLRowGlyph.columnWidth(scaledMetric(HLLayout.rowIcon, relativeTo = Font.TextStyle.subheadline))
    if (image == null) return Box(modifier.height(width * HLRowPicture.heightRatio), Alignment.Center) { HLRowGlyph(symbol) }
    val shape = RoundedRectangle(HLRadius.xs * (width / HLSettingsIconChip.baseSide))
    // A white page on a light card needs an edge.
    androidx.compose.foundation.Image(
        image, contentDescription = null,
        modifier.size(width, width * HLRowPicture.heightRatio).clip(shape).strokeBorder(HLColor.separator, HLCardSurface.hairlineWidth, shape),
        alignment = Alignment.TopCenter, contentScale = ContentScale.Crop,
    )
}

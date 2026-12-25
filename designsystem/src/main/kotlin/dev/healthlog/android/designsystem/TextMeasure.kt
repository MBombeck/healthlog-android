package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** `NSString.size(withAttributes:)`: how wide a text stands on one line in [font], for a drawing that places its names itself. */
@Composable
fun rememberTextWidth(font: Font): (String) -> Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = font.textStyle()
    return remember(measurer, density, style) {
        val known = mutableMapOf<String, Dp>()
        val measure: (String) -> Dp = { text ->
            known.getOrPut(text) {
                // One pixel more: a text that is given exactly its own width may still break.
                with(density) { (measurer.measure(text, style, maxLines = 1, softWrap = false).size.width + 1).toDp() }
            }
        }
        measure
    }
}

/** `UIFont.lineHeight` of a text style at the text size of the phone. */
@Composable
fun textLineHeight(style: Font.TextStyle): Dp {
    val text = Font.system(style).textStyle()
    return with(LocalDensity.current) { if (text.lineHeight.isEm) text.fontSize.toDp() * text.lineHeight.value else 0.dp }
}

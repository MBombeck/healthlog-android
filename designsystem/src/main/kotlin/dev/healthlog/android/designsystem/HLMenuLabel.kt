package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics

object HLMenuSign {
    const val symbol = "chevron.up.chevron.down"
    val font: Font = Font.hlFootnote.weight(Font.Weight.semibold)
}

/** The sign that says "this opens a choice menu". A single chevron down means "unfolded" ([HLDisclosureChevron], [HLLinkButton]). */
@Composable
fun HLMenuSign(modifier: Modifier = Modifier, ink: Color = HLText.secondary) = Image(HLMenuSign.symbol, modifier.clearAndSetSemantics {}, HLMenuSign.font, ink)

object HLMenuLabel {
    /** How far a value that keeps one line may shrink before it would be cut. */
    const val minimumScale = 0.7f

    /** Lines the value may take: null for as many as it needs. */
    fun lineLimit(keepsOneLine: Boolean): Int? = if (keepsOneLine) 1 else null
}

/**
 * The label of a menu that stands on its own, outside a form row
 * ([HLFormPicker]): the chosen value with the menu sign after it, in the size
 * and ink of a setting's value. It takes the lines it needs at every text size;
 * [keepsOneLine] is for a single word that would break inside itself and
 * shrinks instead. The menu around it says what is chosen, the sign is silent.
 */
@Composable
fun HLMenuLabel(value: String, modifier: Modifier = Modifier, keepsOneLine: Boolean = false) = Row(modifier, Arrangement.spacedBy(HLSpace.xs)) {
    val ink = HLRowValue.Emphasis.setting
    val room = Modifier.weight(1f, fill = false).alignByBaseline()
    if (keepsOneLine) {
        Text(value, room, ink.font, ink.tint, HLMenuLabel.lineLimit(keepsOneLine = true), HLMenuLabel.minimumScale)
    } else {
        HuggingText(value, room, ink.font, ink.tint)
    }
    HLMenuSign(Modifier.alignByBaseline())
}

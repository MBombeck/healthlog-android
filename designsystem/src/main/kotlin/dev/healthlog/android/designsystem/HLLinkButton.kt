package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp

object HLLinkButton {
    /** Where the link stands in its row. */
    enum class Alignment {
        /** Centred under a card or at the end of a section. */
        center,

        /** At the leading edge of a card, as a quiet action. */
        leading,
    }

    /** Height of the tap area. The visible part is one line of text. */
    val hitHeight: Dp = HLHitTarget.minimum

    fun frameAlignment(alignment: Alignment): androidx.compose.ui.Alignment.Horizontal =
        if (alignment == Alignment.center) androidx.compose.ui.Alignment.CenterHorizontally else androidx.compose.ui.Alignment.Start

    fun textAlignment(alignment: Alignment): TextAlign = if (alignment == Alignment.center) TextAlign.Center else TextAlign.Start

    // omitted: pushesDestination: the push is an action here, the caller adds the route to its router
}

/**
 * The quiet text action: 15 semibold in the secondary ink. A symbol stands
 * before the words, an onward chevron after them; [isExpanded] shows that the
 * link unfolds content beneath it.
 */
@Composable
fun HLLinkButton(
    title: String,
    modifier: Modifier = Modifier,
    systemImage: String? = null,
    alignment: HLLinkButton.Alignment = HLLinkButton.Alignment.center,
    isExpanded: Boolean? = null,
    enabled: Boolean = true,
    action: () -> Unit,
) {
    val state = isExpanded?.let { localizedString(if (it) "Expanded" else "Collapsed") }
    val follows = systemImage != null && HLButtonLabel.iconFollowsTitle(systemImage)
    val icon = @Composable { name: String -> Image(name, font = Font.hlFootnote.weight(Font.Weight.semibold), foregroundStyle = HLText.secondary) }
    Button(action, modifier.semantics { if (state != null) stateDescription = state }, enabled) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = HLLinkButton.hitHeight),
            horizontalArrangement = Arrangement.spacedBy(HLSpace.xs, HLLinkButton.frameAlignment(alignment)),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            if (systemImage != null && !follows) icon(systemImage)
            HuggingText(
                title,
                Modifier.weight(1f, fill = false),
                Font.hlSubhead.weight(Font.Weight.semibold),
                HLText.secondary,
                multilineTextAlignment = HLLinkButton.textAlignment(alignment),
            )
            if (systemImage != null && follows) icon(systemImage)
            if (isExpanded != null) icon(if (isExpanded) "chevron.up" else "chevron.down")
        }
    }
}

// inlined: font hlFootnote 1 of 3: one icon for the three places it can stand in

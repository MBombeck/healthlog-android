package dev.healthlog.android.designsystem

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

object HLProseBlock {
    /** Lines shown before "Show more". */
    const val lineLimit = 3
}

/**
 * Running text inside a card: the `prose` role, at most three lines, and "Show
 * more" under it when the text is longer. What a server writes can be a
 * paragraph; the block keeps the card to three lines, so the text never decides
 * how tall the page is.
 */
@Composable
fun HLProseBlock(text: String, modifier: Modifier = Modifier) {
    var isExpanded by rememberSaveable(text) { mutableStateOf(false) }
    // Only the limited text can say whether lines are held back.
    var holdsBack by remember(text, LocalDynamicTypeSize.current) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().animateContentSize(hlAnimation(tween(250, easing = EaseInOut)))) {
        Text(
            text, Modifier.fillMaxWidth(), HLTextRole.prose.font, HLTextRole.prose.color,
            lineLimit = if (isExpanded) null else HLProseBlock.lineLimit,
            onTextLayout = { if (!isExpanded) holdsBack = it.hasVisualOverflow },
        )
        if (holdsBack) {
            HLLinkButton(localizedString(if (isExpanded) "Show fewer" else "Show more"), alignment = HLLinkButton.Alignment.leading, isExpanded = isExpanded) { isExpanded = !isExpanded }
        }
    }
}
// omitted: wholeTextProbe, limitedHeight, wholeHeight: the text itself says that lines are held back

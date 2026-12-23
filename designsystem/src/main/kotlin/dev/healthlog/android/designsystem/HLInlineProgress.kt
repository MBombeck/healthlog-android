package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription

object HLInlineProgress {
    /** One size for every spinner in content. */
    val controlSize: ControlSize = ControlSize.small
}

/**
 * The one spinner inside content, with a few words beside it if there are any:
 * a part of a card that is still on its way, the next page of a list. A page
 * that loads for the first time shows its skeleton ([HLStateContainer]).
 */
@Composable
fun HLInlineProgress(title: String? = null, modifier: Modifier = Modifier) {
    val spoken = title ?: localizedString("Loading")
    Row(
        modifier.clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(HLSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProgressView(controlSize = HLInlineProgress.controlSize, tint = HLText.secondary)
        if (title != null) Text(title, HLTextRole.note)
    }
}

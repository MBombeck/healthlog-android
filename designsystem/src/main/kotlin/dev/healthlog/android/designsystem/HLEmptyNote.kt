package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign

object HLEmptyNote {
    /** Font of the note. */
    val font: Font = Font.hlSubhead
}

/** Missing data inside a card: one quiet line where the content would be. A whole page without data takes [HLEmptyState]. */
@Composable
fun HLEmptyNote(text: String, modifier: Modifier = Modifier, alignment: HLEmptyNoteAlignment = HLEmptyNoteAlignment.leading) =
    Text(text, modifier.fillMaxWidth(), HLEmptyNote.font, HLText.secondary, multilineTextAlignment = alignment.text)

/** Where an [HLEmptyNote] stands across its width. */
enum class HLEmptyNoteAlignment(
    // omitted: frame: the text fills the width, its own alignment is enough
    val text: TextAlign,
) {
    /** At the leading edge, under a card head. */
    leading(TextAlign.Start),

    /** Centred, alone in a sheet or a free area. */
    center(TextAlign.Center),
}

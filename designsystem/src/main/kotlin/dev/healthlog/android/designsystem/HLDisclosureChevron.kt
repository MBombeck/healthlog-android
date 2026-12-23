package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics

object HLDisclosureChevron {
    /** The text size up to which the glyph grows. Android's largest one is that size, so nothing has to stop it here. */
    val largestTypeSize: DynamicTypeSize = DynamicTypeSize.accessibility1
}

/** The one trailing chevron. [expanded] turns it into the sign of a row that unfolds; [tint] is for a dark hero only. */
@Composable
fun HLDisclosureChevron(modifier: Modifier = Modifier, expanded: Boolean? = null, tint: Color = HLText.tertiary) = Image(
    if (expanded == true) "chevron.down" else "chevron.right",
    // The row's own label carries the meaning.
    modifier.clearAndSetSemantics {},
    Font.hlFootnote.weight(Font.Weight.semibold),
    tint,
)

package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HLIconTextRow {
    /** The one icon column of every info row. Its glyphs keep their size, so the column does not grow with the text. */
    val iconColumnWidth: Dp = 20.dp
}

/** The one icon-and-sentence row: one icon column, one text style, aligned at the top so a wrapped sentence stays beside its symbol. */
@Composable
fun HLIconTextRow(icon: String, text: String, modifier: Modifier = Modifier) = HLRowLayout(
    title = text,
    modifier = modifier,
    configuration = HLRowConfiguration.statement,
    leading = {
        HlInfoIconColumn(Modifier.clearAndSetSemantics {}) { Image(icon, font = Font.hlIcon(HLIconSize.md), foregroundStyle = HLText.secondary) }
    },
)

/** `.hlInfoIconColumn(alignment:)` */
@Composable
internal fun HlInfoIconColumn(modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) =
    Box(modifier.width(HLIconTextRow.iconColumnWidth), contentAlignment = alignment) { content() }

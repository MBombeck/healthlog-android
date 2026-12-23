package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** Published measures of a form row, so the row grid can be checked. */
object HLFormRowMetrics {
    /** The one switch for the line between two rows: none, as none stands between the rows of a card. */
    const val separator = false

    val insets: PaddingValues = PaddingValues(horizontal = HLLayout.cardInset, vertical = HLLayout.rowSpacing / 2)

    /** The corners the system gives a section of an inset grouped list. */
    internal val sectionRadius: Dp = 26.dp
}

/**
 * The system's `Form` with `hlPageMargins()` and `hlFormRowSurface()`: sections
 * on the page's background, in the page's margins, a card gap apart. All rows
 * exist at once, as a form has few.
 */
@Composable
fun HLForm(modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState(), content: @Composable () -> Unit) {
    HLPage(modifier, scrollState = scrollState) {
        // A header knows that the section gap is above it and nothing below it.
        CompositionLocalProvider(LocalHlContainerGap provides HLContainerGap(before = HLLayout.cardGap, after = 0.dp)) { content() }
    }
}

/**
 * `Section { } header: { } footer: { }`. Every element [content] puts out is one
 * row: at least a row pitch high, with the card's inset at the sides and half
 * the row spacing above and below.
 */
@Composable
fun Section(
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        header?.invoke()
        FormRows(
            Modifier
                .clip(RoundedRectangle(HLFormRowMetrics.sectionRadius))
                .background(HLSurface.secondary),
            content,
        )
        if (footer != null) {
            Column(Modifier.padding(start = HLLayout.cardInset, top = HLSpace.sm, end = HLLayout.cardInset), Arrangement.spacedBy(HLSpace.xs)) {
                TextEnvironment(font = Font.hlFootnote, foregroundStyle = SystemColor.secondaryLabel) { footer() }
            }
        }
    }
}

@Composable
private fun FormRows(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { rows, constraints ->
    val side = HLLayout.cardInset.roundToPx()
    val above = (HLLayout.rowSpacing / 2).roundToPx()
    val pitch = HLLayout.rowPitch.roundToPx()
    val width = constraints.maxWidth
    val inner = max(0, width - side * 2)
    val placed = rows.map { it.measure(Constraints(minWidth = 0, maxWidth = inner)) }
    val heights = placed.map { max(pitch, it.height + above * 2) }
    layout(width, heights.sum()) {
        var y = 0
        placed.forEachIndexed { index, row ->
            row.placeRelative(side, y + (heights[index] - row.height) / 2)
            y += heights[index]
        }
    }
}

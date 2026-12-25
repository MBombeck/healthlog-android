package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.opacity

/** Whether the views draw blocks in the place of their words. */
internal val LocalIsRedacted = staticCompositionLocalOf { false }

/**
 * `.redacted(reason: .placeholder)`: [content] keeps its size, takes no tap,
 * says nothing, and every text marked with [redactable] is a block.
 */
@Composable
internal fun Redacted(modifier: Modifier = Modifier, content: @Composable () -> Unit) = CompositionLocalProvider(LocalIsRedacted provides true) {
    Box(modifier.clearAndSetSemantics {}, propagateMinConstraints = true) {
        Disabled(true) { content() }
    }
}

/** A block of [lines] rounded lines in the place of the text, while the view is redacted. */
@Composable
internal fun Modifier.redactable(lines: Int = 1): Modifier {
    if (!LocalIsRedacted.current) return this
    val ink = HLText.primary.opacity(0.08f)
    return drawWithContent {
        val line = size.height / lines
        val height = line * 0.7f
        repeat(lines) { index ->
            // The last line of a paragraph ends early.
            val width = if (lines > 1 && index == lines - 1) size.width * 0.6f else size.width
            drawRoundRect(ink, Offset(0f, index * line + (line - height) / 2), Size(width, height), CornerRadius(4.dp.toPx()))
        }
    }
}

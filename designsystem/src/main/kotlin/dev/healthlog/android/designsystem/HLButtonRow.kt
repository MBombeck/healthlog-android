package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** How high the buttons of an [HLButtonRow] stand. */
enum class HLButtonRowSize {
    /** The height of every other button. */
    regular,

    /** The hit-target floor and the smaller type, for a row inside a card. */
    small,
}

/** The size the enclosing [HLButtonRow] gives its buttons (`hlButtonRowSize`). */
internal val LocalHlButtonRowSize = compositionLocalOf { HLButtonRowSize.regular }

/**
 * Several actions of equal rank in one row, all equally wide: three amounts to
 * add, three answers to a question. None is the main action; a main action and
 * the one beside it are an [HLButtonPair]. They stand one above the other from
 * the first accessibility text size on, and below that as soon as one of them
 * no longer has room for its whole label on one line.
 */
@Composable
fun HLButtonRow(modifier: Modifier = Modifier, size: HLButtonRowSize = HLButtonRowSize.regular, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalHlButtonRowSize provides size) {
        val stacked = @Composable {
            Column(verticalArrangement = Arrangement.spacedBy(HLLayout.buttonGap), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
        val beside = @Composable { HLEqualWidthRow(HLLayout.buttonGap, content = content) }
        ViewThatFits(modifier, if (LocalDynamicTypeSize.current.isAccessibilitySize) listOf(stacked) else listOf(beside, stacked))
    }
// inlined: arranged: HLButtonRow

package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp

object HLLoadMoreRow {
    /** How the next page is asked for. */
    enum class Trigger {
        /** The row loads when it appears: the last row of a list. */
        onAppear,

        /** The link "Load more": the end of a page of cards. */
        link,
    }

    /** What the row shows. */
    sealed interface Shape {
        data object Hidden : Shape
        data object Link : Shape

        /** The spinner; [loadsOnAppear] when its appearing asks for the page. */
        data class Progress(val loadsOnAppear: Boolean) : Shape
    }

    const val identifier = "hl.loadMore"

    /** Link and spinner stand at the same height, so nothing below jumps. */
    val height: Dp = HLLinkButton.hitHeight

    fun shape(hasMore: Boolean, isLoading: Boolean, trigger: Trigger): Shape = when {
        !hasMore -> Shape.Hidden
        trigger == Trigger.onAppear -> Shape.Progress(loadsOnAppear = !isLoading)
        isLoading -> Shape.Progress(loadsOnAppear = false)
        else -> Shape.Link
    }
}

/**
 * The end of a list that has more: one form for "load more" everywhere.
 *
 * One that loads by itself asks once each time it comes into sight. A page that
 * failed is not asked for again while the row just stands there; [rows], how many
 * stand above it, tells it that a page came and left it in sight.
 */
@Composable
fun HLLoadMoreRow(
    hasMore: Boolean,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    trigger: HLLoadMoreRow.Trigger = HLLoadMoreRow.Trigger.link,
    rows: Int = 0,
    load: () -> Unit,
) {
    when (val shape = HLLoadMoreRow.shape(hasMore, isLoading, trigger)) {
        HLLoadMoreRow.Shape.Hidden -> Unit
        HLLoadMoreRow.Shape.Link -> HLLinkButton(localizedString("Load more"), modifier.testTag(HLLoadMoreRow.identifier), action = load)
        is HLLoadMoreRow.Shape.Progress -> {
            // Most lists here lay out every row at once, so "appears" is when it can be seen, not when it is made.
            var isVisible by remember { mutableStateOf(false) }
            Box(modifier.onGloballyPositioned { isVisible = !it.boundsInWindow().isEmpty }.fillMaxWidth().heightIn(min = HLLoadMoreRow.height), contentAlignment = Alignment.Center) {
                HLInlineProgress(modifier = Modifier.testTag(HLLoadMoreRow.identifier))
            }
            if (trigger == HLLoadMoreRow.Trigger.onAppear) {
                val asks by rememberUpdatedState(shape.loadsOnAppear)
                val next by rememberUpdatedState(load)
                LaunchedEffect(rows) {
                    // The rows that just came have to push it down first.
                    withFrameNanos {}
                    snapshotFlow { isVisible }.collect { if (it && asks) next() }
                }
            }
        }
    }
}

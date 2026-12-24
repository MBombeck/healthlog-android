package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.util.Task

// One block of a page that is on its way or did not arrive. The card and its heading stay; only the block inside them
// changes. A whole page takes HLStateContainer, a list HLAsyncListScreen, a small part of a card HLInlineProgress.

/** The placeholder of a chart or a trace: the height of what comes, so nothing moves when it arrives. */
@Composable
fun HLBlockLoading(height: Dp, modifier: Modifier = Modifier) =
    BlockLoading(modifier) { HLSkeleton(HLSkeleton.Shape.rect, height = height, cornerRadius = HLRadius.sm) }

/** The placeholder of rows of a card or of a list section. */
@Composable
fun HLBlockLoading(rows: Int, modifier: Modifier = Modifier) = BlockLoading(modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        repeat(rows) { Box(Modifier.heightIn(min = HLLayout.rowMinHeight), Alignment.CenterStart) { HLSkeletonRow() } }
    }
}

@Composable
private fun BlockLoading(modifier: Modifier, form: @Composable () -> Unit) {
    val loading = localizedString("Loading")
    Box(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = loading }) { form() }
}

/** A block that could not be loaded: one sentence and the link that tries again. The sentence names what is missing, never why. */
@Composable
fun HLBlockFailure(modifier: Modifier = Modifier, message: String = localizedString("async.list.error.title"), retryIdentifier: String? = null, retry: suspend () -> Unit) =
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLEmptyNote(message)
        HLLinkButton(HLControlWord.retry.text, Modifier.testTag(retryIdentifier ?: "hl.block.retry"), systemImage = "arrow.clockwise", alignment = HLLinkButton.Alignment.leading) {
            Task { retry() }
        }
    }

// omitted: Form, plot, form: two functions, one for each

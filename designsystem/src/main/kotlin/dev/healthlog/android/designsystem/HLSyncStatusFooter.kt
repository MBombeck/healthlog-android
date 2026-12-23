package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

object HLSyncStatusFooter {
    /** Only the start page tells every state; every other page only what needs attention. */
    enum class Scope { today, realStateOnly }

    // omitted: screenLoading, firstLoginPreparing, scope: the page resolves the state, see SyncStatusCaption
}

/** [SyncStatusCaption] at the foot of a page. */
@Composable
fun HLSyncStatusFooter(state: SyncStatusCaption.CaptionState, modifier: Modifier = Modifier) = SyncStatusCaption(state, modifier.padding(top = HLSpace.sm))

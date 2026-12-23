package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

object HLSyncStatusFooter {
    /** Only the start page tells every state; every other page only what needs attention. */
    enum class Scope { today, realStateOnly }
}

/**
 * [SyncStatusCaption] at the foot of a page. It reads the state from the
 * environment, so a write that was given up is said on every page that has
 * this line, and a page without an app behind it stays as it is.
 */
@Composable
fun HLSyncStatusFooter(
    screenLoading: Boolean = false,
    firstLoginPreparing: Boolean = false,
    scope: HLSyncStatusFooter.Scope = HLSyncStatusFooter.Scope.realStateOnly,
    modifier: Modifier = Modifier,
) = SyncStatusCaption(screenLoading, firstLoginPreparing, realStateOnly = scope == HLSyncStatusFooter.Scope.realStateOnly, modifier.padding(top = HLSpace.sm))

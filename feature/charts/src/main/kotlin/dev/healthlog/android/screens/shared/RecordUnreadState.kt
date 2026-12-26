package dev.healthlog.android.screens.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.stores.RecordRefreshResult

/** A record's page while it has nothing to show: still reading, not read, or gone. Null is the read that still runs. */
@Composable
fun RecordUnreadState(answer: RecordRefreshResult?, icon: String, goneTitle: String, goneIdentifier: String, retry: suspend () -> Unit) = HlStateFreeArea {
    when (answer) {
        null -> HLInlineProgress()
        RecordRefreshResult.failed -> HLErrorState(retry)
        RecordRefreshResult.read, RecordRefreshResult.gone -> HLEmptyState(icon, goneTitle, Modifier.testTag(goneIdentifier))
    }
}

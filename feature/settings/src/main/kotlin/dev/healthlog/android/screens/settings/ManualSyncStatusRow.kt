package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.ManualSyncOutcome
import dev.healthlog.android.models.ManualSyncResult
import dev.healthlog.android.models.ManualSyncState
import dev.healthlog.android.util.localized
import kotlin.math.ceil

/** What became of a sync someone started by hand. */
@Composable
fun ManualSyncStatusRow(state: ManualSyncState, providerName: String) {
    if (!state.hasMessage) return
    Row(Modifier.semantics(mergeDescendants = true) {}.testTag("integration.sync.status"), Arrangement.spacedBy(HLSpace.sm), Alignment.Top) {
        Image(state.icon, font = Font.hlIcon(HLIconSize.sm), foregroundStyle = state.tint)
        Text(message(state, providerName), HLTextRole.rowSubtitle, Modifier.weight(1f))
    }
}

private fun message(state: ManualSyncState, providerName: String): String = when (state) {
    is ManualSyncState.Idle, is ManualSyncState.Running -> ""
    is ManualSyncState.RateLimited -> {
        val retryAfter = state.retryAfter
        if (retryAfter != null && retryAfter > 0) {
            localized("integration.sync.rateLimited.seconds", ceil(retryAfter).toLong())
        } else {
            localized("integration.sync.rateLimited")
        }
    }
    is ManualSyncState.UpstreamUnavailable -> localized("integration.sync.upstreamUnavailable", providerName)
    is ManualSyncState.Finished -> finishedMessage(state.outcome)
    is ManualSyncState.Queued -> localized("integration.sync.queued")
    is ManualSyncState.AlreadyRunning -> localized("integration.sync.alreadyRunning")
}

private fun finishedMessage(result: ManualSyncResult): String = when (result.outcome) {
    ManualSyncOutcome.empty -> localized("integration.sync.empty")
    ManualSyncOutcome.success -> localized("integration.sync.success %lld", result.imported)
    ManualSyncOutcome.partial -> localized("integration.sync.partial %lld", result.imported)
    ManualSyncOutcome.failed -> localized("integration.sync.nothingLanded")
}

private val ManualSyncState.icon: String
    get() = when (this) {
        is ManualSyncState.Idle, is ManualSyncState.Running -> "arrow.triangle.2.circlepath"
        is ManualSyncState.RateLimited, is ManualSyncState.Queued, is ManualSyncState.AlreadyRunning -> "clock"
        is ManualSyncState.UpstreamUnavailable -> "antenna.radiowaves.left.and.right.slash"
        is ManualSyncState.Finished -> when (outcome.outcome) {
            ManualSyncOutcome.success -> "checkmark.circle.fill"
            ManualSyncOutcome.empty -> "checkmark.circle"
            ManualSyncOutcome.partial -> "exclamationmark.triangle.fill"
            ManualSyncOutcome.failed -> "xmark.circle.fill"
        }
    }

private val ManualSyncState.tint: Color
    @Composable get() = when (this) {
        is ManualSyncState.Idle, is ManualSyncState.Running -> HLText.tertiary
        is ManualSyncState.RateLimited, is ManualSyncState.Queued, is ManualSyncState.AlreadyRunning -> HLText.secondary
        is ManualSyncState.UpstreamUnavailable -> HLColor.statusWarn
        is ManualSyncState.Finished -> when (outcome.outcome) {
            ManualSyncOutcome.success -> HLColor.statusOK
            ManualSyncOutcome.empty -> HLText.secondary
            ManualSyncOutcome.partial -> HLColor.statusWarn
            ManualSyncOutcome.failed -> HLColor.statusBad
        }
    }

// inlined: rateLimitedMessage: message

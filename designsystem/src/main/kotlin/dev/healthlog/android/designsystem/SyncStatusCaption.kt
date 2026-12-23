package dev.healthlog.android.designsystem

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncPhase
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.util.Locale

object SyncStatusCaption {
    /** What the line says. */
    sealed interface CaptionState {
        data object Preparing : CaptionState
        data class Syncing(val pending: Int) : CaptionState
        data class Queued(val count: Int) : CaptionState
        data object Transmitted : CaptionState
        data class LastSynced(val at: Instant) : CaptionState
        data class Attention(val attention: SyncAttention) : CaptionState
        data class FailedSince(val at: Instant) : CaptionState
        data class StaleSince(val at: Instant) : CaptionState
        data object Hidden : CaptionState
    }

    /** The line of the start page: every state, the last sync in the end. */
    fun resolve(
        firstLoginPreparing: Boolean,
        isInFlight: Boolean,
        lastSyncAt: Instant?,
        phase: SyncPhase = SyncPhase.idle,
        activeSyncCount: Int = 0,
        queuedWriteCount: Int = 0,
        showsDrainConfirmation: Boolean = false,
    ): CaptionState = when {
        firstLoginPreparing -> CaptionState.Preparing
        phase == SyncPhase.syncing || isInFlight -> CaptionState.Syncing(pending = activeSyncCount)
        (phase == SyncPhase.done || showsDrainConfirmation) && lastSyncAt != null -> CaptionState.Transmitted
        queuedWriteCount > 0 && lastSyncAt != null -> CaptionState.Queued(queuedWriteCount)
        lastSyncAt != null -> CaptionState.LastSynced(lastSyncAt)
        else -> CaptionState.Hidden
    }

    /** The line of every other page: only what needs attention. */
    fun resolveRealStateOnly(firstLoginPreparing: Boolean, attention: SyncAttention?, lastSyncAt: Instant?): CaptionState = when {
        firstLoginPreparing -> CaptionState.Preparing
        attention == null -> CaptionState.Hidden
        attention == SyncAttention.Failed && lastSyncAt != null -> CaptionState.FailedSince(lastSyncAt)
        attention is SyncAttention.Stale && lastSyncAt != null -> CaptionState.StaleSince(lastSyncAt)
        else -> CaptionState.Attention(attention)
    }

    internal fun syncTimeText(at: Instant): String =
        if (Calendar.current.isDate(at, inSameDayAs = HLClock.now())) HLDateFormat.time(at) else LocaleFormats.current.date(at, "MMMdjm", Locale.getDefault(), HLClock.zone())
}

// omitted: screenLoading, firstLoginPreparing, realStateOnly: the page resolves the state from the sync store, which :designsystem does not know

/** The quiet line at the foot of a page that says how current it is. States fade into each other, at once with animations turned off. */
@Composable
fun SyncStatusCaption(state: SyncStatusCaption.CaptionState, modifier: Modifier = Modifier) {
    Crossfade(state, modifier.fillMaxWidth(), hlAnimation(androidx.compose.animation.core.tween(250)), label = "sync") { shown ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (shown) {
                SyncStatusCaption.CaptionState.Preparing -> Line(localizedString("sync.status.preparing"), "sync.status.preparing")
                is SyncStatusCaption.CaptionState.Syncing ->
                    if (shown.pending == 0) {
                        Line(localizedString("sync.status.syncing"), "sync.status.syncing")
                    } else {
                        Line(localizedString("sync.status.syncingCount %lld", shown.pending), "sync.status.syncingCount")
                    }
                is SyncStatusCaption.CaptionState.Queued -> Line(localizedString("sync.status.queued %lld", shown.count), "sync.status.queued")
                SyncStatusCaption.CaptionState.Transmitted -> Line(localizedString("sync.status.transmitted"), "sync.status.transmitted")
                is SyncStatusCaption.CaptionState.LastSynced ->
                    Line(localizedString("sync.status.lastSynced %@", SyncStatusCaption.syncTimeText(shown.at)), "sync.status.lastSynced")
                is SyncStatusCaption.CaptionState.FailedSince ->
                    Line(localizedString("sync.status.failedSince %@", SyncStatusCaption.syncTimeText(shown.at)), "sync.status.attention")
                is SyncStatusCaption.CaptionState.StaleSince ->
                    Line(localizedString("sync.status.staleSince %@", SyncStatusCaption.syncTimeText(shown.at)), "sync.status.attention")
                is SyncStatusCaption.CaptionState.Attention -> Line(SyncActivityCopy.attention(shown.attention), "sync.status.attention")
                SyncStatusCaption.CaptionState.Hidden -> Unit
            }
        }
    }
}

@Composable
private fun Line(text: String, identifier: String) =
    Text(text, Modifier.testTag(identifier), HLTextRole.footnote.font.monospacedDigit(), HLTextRole.footnote.color, multilineTextAlignment = TextAlign.Center)

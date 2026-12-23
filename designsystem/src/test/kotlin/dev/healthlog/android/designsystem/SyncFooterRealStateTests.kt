package dev.healthlog.android.designsystem

import dev.healthlog.android.designsystem.SyncStatusCaption.CaptionState
import dev.healthlog.android.stores.SyncActivity
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncChannel
import dev.healthlog.android.stores.SyncPhase
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SyncFooterRealStateTests {
    private val stamp = Instant.ofEpochSecond(1_700_000_000)

    private fun state(attention: SyncAttention?, lastSyncAt: Instant? = stamp, preparing: Boolean = false) =
        SyncStatusCaption.resolveRealStateOnly(preparing, attention, lastSyncAt)

    @Test
    fun `a healthy state shows nothing`() = assertEquals(CaptionState.Hidden, state(null))

    @Test
    fun `an old or failed sync names the time of the last one`() {
        assertEquals(CaptionState.FailedSince(stamp), state(SyncAttention.Failed))
        assertEquals(CaptionState.StaleSince(stamp), state(SyncAttention.Stale(since = stamp)))
        assertEquals(CaptionState.Attention(SyncAttention.Failed), state(SyncAttention.Failed, lastSyncAt = null))
    }

    @Test
    fun `outside the start page no state reads as the plain last-synced line`() {
        for (attention in listOf(null, SyncAttention.Failed, SyncAttention.Stale(stamp), SyncAttention.Queued(2), SyncAttention.FailedWrites(1))) {
            for (last in listOf(stamp, null)) assertFalse("$attention", state(attention, last) is CaptionState.LastSynced)
        }
    }

    @Test
    fun `waiting and given-up writes are said as what they are`() {
        assertEquals(CaptionState.Attention(SyncAttention.Queued(3)), state(SyncAttention.Queued(3)))
        assertEquals(CaptionState.Attention(SyncAttention.FailedWrites(2)), state(SyncAttention.FailedWrites(2)))
        assertEquals(CaptionState.Preparing, state(SyncAttention.Failed, preparing = true))
    }

    @Test
    fun `a running sync is not a state the footer reports`() {
        val attention = SyncAttention.resolve(
            isInFlight = true, failedWriteCount = 0, handshakeFailed = false, queuedWriteCount = 4, queuedSince = stamp,
            lastSync = SyncActivity(stamp, SyncChannel.foreground), now = stamp.plusSeconds(3600),
        )
        assertEquals(CaptionState.Hidden, state(attention))
    }

    @Test
    fun `the start page tells every state`() {
        assertEquals(CaptionState.Syncing(2), SyncStatusCaption.resolve(false, false, stamp, SyncPhase.syncing, activeSyncCount = 2))
        assertEquals(CaptionState.Transmitted, SyncStatusCaption.resolve(false, false, stamp, SyncPhase.done))
        assertEquals(CaptionState.Queued(1), SyncStatusCaption.resolve(false, false, stamp, queuedWriteCount = 1))
        assertEquals(CaptionState.LastSynced(stamp), SyncStatusCaption.resolve(false, false, stamp))
        assertEquals(CaptionState.Hidden, SyncStatusCaption.resolve(false, false, null))
    }
}

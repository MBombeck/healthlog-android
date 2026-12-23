package dev.healthlog.android.stores

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.serialization.Serializable

// The words of the one source that knows when this device last spoke to the server.

/** Where a sync stands. From `SyncStateStore.swift`, which holds one. */
enum class SyncPhase { idle, syncing, done }

enum class SyncChannel(override val rawValue: String) : RawRepresentable {
    foreground("foreground"),
    background("background"),
    // omitted: current: whether the app is in front is known to :app, which passes it
}

/** One exchange with the server that went through. */
@Serializable
data class SyncActivity(val at: WireDate, val channel: SyncChannel) {
    companion object {
        internal fun latest(candidates: List<SyncActivity?>): SyncActivity? = candidates.filterNotNull().maxByOrNull { it.at }
    }
}

/** What the reader has to know: writes that failed, a sync that failed, writes that wait, data that is old. */
sealed interface SyncAttention {
    data class FailedWrites(val count: Int) : SyncAttention
    data object Failed : SyncAttention
    data class Queued(val count: Int) : SyncAttention
    data class Stale(val since: Instant) : SyncAttention

    companion object {
        /** Seconds. */
        internal const val staleAfter = 24 * 60 * 60.0
        internal const val queuedAfter = 10.0

        fun resolve(
            isInFlight: Boolean,
            failedWriteCount: Int,
            handshakeFailed: Boolean,
            queuedWriteCount: Int,
            queuedSince: Instant?,
            lastSync: SyncActivity?,
            now: Instant,
        ): SyncAttention? = when {
            failedWriteCount > 0 -> FailedWrites(failedWriteCount)
            isInFlight -> null
            handshakeFailed -> Failed
            queuedWriteCount > 0 && queuedSince != null && now.timeIntervalSince(queuedSince) >= queuedAfter -> Queued(queuedWriteCount)
            lastSync != null && now.timeIntervalSince(lastSync.at) > staleAfter -> Stale(since = lastSync.at)
            else -> null
        }
    }
}

enum class SyncIndicatorGlyph {
    syncing,
    done,
    ;

    companion object {
        fun resolve(phase: SyncPhase, isLoading: Boolean): SyncIndicatorGlyph? = when (phase) {
            SyncPhase.syncing -> syncing
            SyncPhase.done -> done
            SyncPhase.idle -> if (isLoading) syncing else null
        }
    }
}

sealed interface SyncSlotGlyph {
    data object Syncing : SyncSlotGlyph
    data object Done : SyncSlotGlyph
    data class Attention(val attention: SyncAttention) : SyncSlotGlyph

    companion object {
        fun resolve(indicator: SyncIndicatorGlyph?, attention: SyncAttention?): SyncSlotGlyph? = when (indicator) {
            SyncIndicatorGlyph.syncing -> Syncing
            SyncIndicatorGlyph.done -> Done
            null -> attention?.let(::Attention)
        }
    }
}

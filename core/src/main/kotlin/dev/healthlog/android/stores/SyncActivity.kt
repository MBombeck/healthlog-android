package dev.healthlog.android.stores

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

// The words of the one source that knows when this device last spoke to the server.

/** Where a sync stands. From `SyncStateStore.swift`, which holds one. */
enum class SyncPhase { idle, syncing, done }

enum class SyncChannel(override val rawValue: String) : RawRepresentable {
    foreground("foreground"),
    background("background"),
    // omitted: current: whether the app is in front is known to :app, which passes it
}

/**
 * What the pages read of `SyncStateStore`. The store is in `:data`, and the
 * blocks that show it are in `:designsystem`, which hands it down as iOS does
 * its environment.
 */
interface SyncStateReading {
    val phase: SyncPhase
    val isLoading: Boolean

    /** Writes that wait. */
    val pendingOutboxCount: Int

    /** With the requests that are on their way. */
    val pendingSyncCount: Int
    val showsDrainConfirmation: Boolean
    val lastSync: SyncActivity?

    fun attention(now: Instant): SyncAttention?

    /** Only a pull asks for it, so it is seen. */
    suspend fun handshake()
}

/** One exchange with the server that went through. `Codable` on iOS for the store that keeps it, which brings its serializer. */
data class SyncActivity(val at: Instant, val channel: SyncChannel) {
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

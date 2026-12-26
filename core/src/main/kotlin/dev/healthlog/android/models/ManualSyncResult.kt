package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** What a sync someone asked for brought. */
@Serializable(with = ManualSyncResult.Serializer::class)
data class ManualSyncResult(
    val imported: Int,
    val failed: Boolean,
    val outcome: ManualSyncOutcome,
    /** Dawarich only: it answers whether the fetch was queued, not how it went. */
    val enqueued: Boolean? = null,
) {
    internal object Serializer : HandWrittenCodable<ManualSyncResult>("ManualSyncResult") {
        override fun init(c: KeyedDecodingContainer): ManualSyncResult {
            val imported = c.decodeIfPresent<Int>("imported") ?: 0
            val failed = c.decodeIfPresent<Boolean>("failed") ?: false
            val outcome = ManualSyncOutcome.entries.fromRawValue(c.decodeIfPresent<String>("outcome")) ?: ManualSyncOutcome.derived(imported, failed)
            return ManualSyncResult(imported, failed, outcome, enqueued = tryOrNull { c.decodeIfPresent<Boolean>("enqueued") })
        }
    }
}

enum class ManualSyncOutcome(override val rawValue: String) : RawRepresentable {
    empty("empty"),
    failed("failed"),
    partial("partial"),
    success("success"),
    ;

    val isSetback: Boolean
        get() = this == failed || this == partial

    companion object {
        /** For a server that only counts. */
        internal fun derived(imported: Int, failed: Boolean): ManualSyncOutcome = when {
            imported <= 0 -> if (failed) ManualSyncOutcome.failed else empty
            else -> if (failed) partial else success
        }
    }
}

/** What became of a sync. A failure is no case here: the line of the connection says it, once. */
sealed interface ManualSyncState {
    data object Idle : ManualSyncState
    data object Running : ManualSyncState
    data class Finished(val outcome: ManualSyncResult) : ManualSyncState

    /** The server took the request and fetches in a moment. */
    data object Queued : ManualSyncState

    /** One for this connection is already under way. */
    data object AlreadyRunning : ManualSyncState

    /** Seconds. */
    data class RateLimited(val retryAfter: Double?) : ManualSyncState
    data object UpstreamUnavailable : ManualSyncState

    val result: ManualSyncResult?
        get() = (this as? Finished)?.outcome
    val hasMessage: Boolean
        get() = this != Idle && this != Running

    /** Nothing about the connection can have changed. */
    val nothingRan: Boolean
        get() = this is RateLimited || this == AlreadyRunning

    companion object {
        fun completed(result: ManualSyncResult): ManualSyncState = when (result.enqueued) {
            true -> Queued
            false -> AlreadyRunning
            null -> Finished(result)
        }

        /** Null for a failure. */
        fun classify(error: Throwable): ManualSyncState? = when {
            error is HLError.RateLimited -> RateLimited(error.retryAfter)
            error !is HLError.Server -> null
            error.status == 429 || error.code == "rate_limited_self" -> RateLimited(retryAfter = null)
            error.code == "sync_in_progress" -> AlreadyRunning
            error.status == 502 -> UpstreamUnavailable
            else -> null
        }
    }
}

package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import kotlinx.serialization.Serializable

/** What a sync someone asked for brought. */
@Serializable(with = ManualSyncResult.Serializer::class)
data class ManualSyncResult(val imported: Int, val failed: Boolean, val outcome: ManualSyncOutcome) {
    internal object Serializer : HandWrittenCodable<ManualSyncResult>("ManualSyncResult") {
        override fun init(c: KeyedDecodingContainer): ManualSyncResult {
            val imported = c.decodeIfPresent<Int>("imported") ?: 0
            val failed = c.decodeIfPresent<Boolean>("failed") ?: false
            val outcome = ManualSyncOutcome.entries.fromRawValue(c.decodeIfPresent<String>("outcome")) ?: ManualSyncOutcome.derived(imported, failed)
            return ManualSyncResult(imported, failed, outcome)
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

sealed interface ManualSyncState {
    data object Idle : ManualSyncState
    data object Running : ManualSyncState
    data class Finished(val outcome: ManualSyncResult) : ManualSyncState

    /** Seconds. */
    data class RateLimited(val retryAfter: Double?) : ManualSyncState
    data object UpstreamUnavailable : ManualSyncState
    data class Failed(val message: String) : ManualSyncState

    val result: ManualSyncResult?
        get() = (this as? Finished)?.outcome
    val hasMessage: Boolean
        get() = this != Idle && this != Running

    companion object {
        fun classify(error: Throwable): ManualSyncState = when {
            error !is HLError -> Failed(localized("integration.sync.failed"))
            error is HLError.RateLimited -> RateLimited(error.retryAfter)
            error is HLError.Server && (error.status == 429 || error.code == "rate_limited_self") -> RateLimited(retryAfter = null)
            error is HLError.Server && error.status == 502 -> UpstreamUnavailable
            else -> Failed(error.userFacingDescription)
        }
    }
}

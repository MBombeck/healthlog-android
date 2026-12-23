package dev.healthlog.android.services

import dev.healthlog.android.util.HLError

/** What became of a refresh. Three answers: a refresh that did not get through is no reason to sign anyone out. */
enum class RefreshOutcome {
    /** A new pair is stored. Send again. */
    refreshed,

    /** The server calls the refresh token dead. The session ends. */
    authFailure,

    /** No network, a 5xx, a limit. The session stays. */
    transient,
    ;

    val didRefresh: Boolean
        get() = this == refreshed

    val shouldLogout: Boolean
        get() = this == authFailure

    companion object {
        const val supersededCode = "auth.refresh.superseded"

        /** Another refresh of this session was faster. */
        fun isSuperseded(error: Throwable): Boolean = error is HLError.Server && error.status == 409 && error.code == supersededCode

        fun classify(error: Throwable): RefreshOutcome {
            if (error !is HLError || isSuperseded(error)) return transient
            return when (error) {
                is HLError.Unauthorized -> authFailure
                is HLError.Server -> {
                    val namedVerdict = error.status in 400..499 && error.code?.startsWith("auth.refresh.") == true
                    if (error.status == 401 || namedVerdict) authFailure else transient
                }
                is HLError.AccountDeletionPending -> authFailure
                is HLError.Network, is HLError.Offline, is HLError.RateLimited, is HLError.Canceled, is HLError.Decoding,
                is HLError.AiUnavailable, is HLError.ModuleDisabled, is HLError.NotPersisted, is HLError.MfaEnrollmentRequired,
                is HLError.WriteConflictUnresolved, is HLError.ServerNotConfigured, is HLError.RefusedWithReason,
                is HLError.IdempotencyReplayInFlight, is HLError.Unknown,
                -> transient
            }
        }
    }
}

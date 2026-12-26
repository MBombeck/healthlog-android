package dev.healthlog.android.services

import dev.healthlog.android.util.HLError

/** What became of a refresh. Three answers: a refresh that did not get through is no reason to sign anyone out. */
enum class RefreshOutcome {
    /** A new pair is stored. Send again. */
    refreshed,

    /** The server calls the refresh token dead. The session ends. */
    authFailure,

    /** No network, a 5xx, a limit, an answer that is not HealthLog's. The session stays. */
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

        /** Every server answers a refresh token it no longer takes with one of these. */
        private val deadTokenCodes = setOf("auth.refresh.reuse", "auth.refresh.revoked", "auth.refresh.invalid")

        /** Only HealthLog itself ends a session, and only in these words. Everything else keeps it. */
        fun classify(error: Throwable): RefreshOutcome {
            val isDead = error is HLError.Server && error.status == 401 && !error.fromElsewhere && error.code in deadTokenCodes
            return if (isDead) authFailure else transient
        }
    }
}

/** Why the server takes the refresh token no longer: `meta.reason`, from 1.51 on. Only logged so far. */
enum class RefreshRefusalReason {
    expired,
    ended,

    /** Not said, or in a word this version does not know. */
    unknown,
    ;

    companion object {
        fun of(error: Throwable): RefreshRefusalReason = entries.find { it.name == (error as? HLError.Server)?.reason } ?: unknown
    }
}

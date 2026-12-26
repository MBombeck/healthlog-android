package dev.healthlog.android.util

import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.AccountDeletionCopy
import java.time.Instant

/** Everything that can go wrong between the app and the server. Two errors with the same content are equal. */
sealed class HLError : Exception(null, null, false, false) {
    data class Network(val underlying: Underlying) : HLError()
    data class Server(val status: Int, val code: String?, override val message: String) : HLError()
    data class Decoding(val detail: String) : HLError()
    data object Unauthorized : HLError() { private fun readResolve(): Any = Unauthorized }

    /** Seconds. */
    data class RateLimited(val retryAfter: Double?) : HLError()
    data object Offline : HLError() { private fun readResolve(): Any = Offline }
    data object Canceled : HLError() { private fun readResolve(): Any = Canceled }

    /** The server refused an AI action because its capability is unavailable. */
    data class AiUnavailable(val refusal: AIRefusal) : HLError()

    /** `403 module.disabled`: the caller treats the module as off, not as a failure. */
    data class ModuleDisabled(val module: String) : HLError()

    /** The write reached neither the server nor the outbox. It is not saved. */
    data class NotPersisted(val detail: String) : HLError()

    /** A guarded write kept losing the race. Nothing was written. */
    data class WriteConflictUnresolved(val code: String) : HLError()

    /** The server still works on an earlier request with this very `Idempotency-Key`: `409` with `X-Idempotent-Replay: false`. */
    data object IdempotencyReplayInFlight : HLError() { private fun readResolve(): Any = IdempotencyReplayInFlight }

    /** No server is set up. The app brings none along. */
    data object ServerNotConfigured : HLError() { private fun readResolve(): Any = ServerNotConfigured }

    /** Refused with a stated reason: `meta.errorCode` says which rule, `meta.reason` which arm of it. */
    data class RefusedWithReason(val code: String, val reason: String) : HLError()

    /** `403 auth.account.deletion_pending`: locked, and erased at [purgeAt]. */
    data class AccountDeletionPending(val purgeAt: Instant?) : HLError()

    /** `403 auth.mfa.enrollment_required`: the account needs a second factor first. */
    data object MfaEnrollmentRequired : HLError() { private fun readResolve(): Any = MfaEnrollmentRequired }
    data class Unknown(val detail: String) : HLError()

    sealed interface Underlying {
        data object Timeout : Underlying { override fun toString() = "timeout" }
        data object ConnectionLost : Underlying { override fun toString() = "connectionLost" }
        data object DnsFailure : Underlying { override fun toString() = "dnsFailure" }
        data object SslPinning : Underlying { override fun toString() = "sslPinning" }

        /** A write was cut off on the wire while its task went on. Nobody meant to cancel it. */
        data object WriteCancelled : Underlying { override fun toString() = "writeCancelled" }
        data class Other(val detail: String) : Underlying { override fun toString() = "other(\"$detail\")" }
    }

    /** A `403` on the register call. */
    val isInvalidInviteError: Boolean
        get() = this is Server && status == 403

    val isMfaStepUpRequired: Boolean
        get() = this is Server && status == 401 && code == "auth.stepup.required"

    val isMedicationIntakeNotTracked: Boolean
        get() = this is Server && status == 422 && code == medicationIntakeNotTrackedCode

    val isServerKeyMismatch: Boolean
        get() = this is Server && status == 503 && code == encryptionKeyMismatchCode

    val isRetriable: Boolean
        get() = when (this) {
            is Network -> underlying != Underlying.WriteCancelled
            is Offline -> true
            is Server -> !isServerKeyMismatch && (status >= 500 || status == 408)
            is RateLimited -> true
            // Says "not yet", never "no": the same key goes back on the wire.
            is IdempotencyReplayInFlight -> true
            else -> false
        }

    val isModuleDisabled: Boolean
        get() = this is ModuleDisabled

    /** Whether a failed optimistic write is kept for later. Not the same as [isRetriable], which rules the loop inside one request. */
    val shouldPersistToOutbox: Boolean
        get() = isRetriable || this == Unauthorized || this == Network(Underlying.WriteCancelled) || isServerKeyMismatch ||
            // The write waits until the second factor exists.
            this == MfaEnrollmentRequired

    /** For a log line: what kind of failure, never a text of the server. */
    val logLabel: String
        get() = if (this is Server) "Server($status, $code)" else javaClass.simpleName

    /** The detailed sentence, for logs. A screen shows [userFacingDescription]. */
    val localizedDescription: String
        get() = when (this) {
            is Network -> localized("error.detail.network %@", underlying)
            // A 5xx may carry an internal message, which never reaches a screen.
            is Server -> if (status in 500..599) userFacingDescription else message
            is Decoding -> localized("error.detail.decoding %@", detail)
            is Unauthorized -> localized("error.detail.unauthorized")
            is RateLimited -> localized("error.detail.rateLimited")
            is IdempotencyReplayInFlight -> localized("error.detail.replayInFlight")
            is Offline -> localized("error.detail.offline")
            is Canceled -> localized("error.detail.canceled")
            is AiUnavailable -> localized("error.detail.aiUnavailable %@", refusal.errorCode)
            is ModuleDisabled -> localized("error.detail.moduleDisabled %@", module)
            is NotPersisted -> localized("error.detail.notPersisted %@", detail)
            is WriteConflictUnresolved -> localized("error.detail.writeConflict %@", code)
            is RefusedWithReason -> localized("error.detail.refused %@ %@", code, reason)
            is ServerNotConfigured -> localized("error.detail.serverNotConfigured")
            is AccountDeletionPending -> AccountDeletionCopy.signInRefusal(purgeAt)
            is MfaEnrollmentRequired -> localized("auth.mfaEnrollmentRequired.signIn")
            is Unknown -> detail
        }

    /** What a person reads. Never the text of a decoding error. */
    val userFacingDescription: String
        get() = when (this) {
            is Network -> if (underlying == Underlying.Timeout) {
                localized("Connection took too long. Please try again.")
            } else {
                localized("No connection. We'll retry automatically.")
            }
            is Offline -> localized("Offline — showing cached values.")
            is Unauthorized -> localized("Sign-in expired. Please sign in again.")
            is RateLimited -> localized("Too many requests. Please try again shortly.")
            is IdempotencyReplayInFlight -> localized("This is still being processed. We'll retry automatically.")
            is Canceled -> ""
            is Server -> when {
                isServerKeyMismatch -> localized("error.server.keyMismatch")
                isMedicationIntakeNotTracked -> localized("med.intake.error.notTracked")
                status == 422 && code == intakeKeyReusedCode -> localized("med.intake.error.notSaved")
                status == 422 && code == "medication.sideEffect.noteRequired" -> localized("glp1.sideEffect.error.noteRequired")
                // The visit a report or a link was made for is gone.
                status == 422 && (code == "export.encounter.unknown" || code == "share-link.encounter.unknown") -> localized("visits.notFound")
                // The server words a 4xx for the person.
                status in 400..499 -> message
                else -> localized("Server error. We're looking into it.")
            }
            is Decoding -> localized("Couldn't read the data. Please try again.")
            is AiUnavailable -> localized("feature_disabled.title")
            is ModuleDisabled -> localized("feature_disabled.title")
            is NotPersisted -> localized("Couldn't save your change. Please try again.")
            is WriteConflictUnresolved ->
                localized("This was changed somewhere else while you were editing. Reopen the screen and make your change again.")
            is RefusedWithReason -> localized("The server didn't accept this. Please check your entry and try again.")
            is ServerNotConfigured -> localized("error.serverNotConfigured")
            is AccountDeletionPending -> AccountDeletionCopy.signInRefusal(purgeAt)
            is MfaEnrollmentRequired -> localized("auth.mfaEnrollmentRequired.signIn")
            is Unknown -> localized("Something went wrong. Please try again.")
        }

    /** The banner's sentence when the banner has its own retry button, without the closing "try again". */
    val retryBannerDescription: String
        get() = when {
            this == Network(Underlying.Timeout) -> localized("error.banner.timeout")
            this is Decoding -> localized("error.banner.decoding")
            this is Unknown -> localized("error.banner.unknown")
            else -> userFacingDescription
        }

    /** The failure says nothing about the write, only about the session it was sent under. */
    val isAuthenticationHold: Boolean
        get() = this == Unauthorized || this == authenticatedSessionChanged || this == MfaEnrollmentRequired

    /** `410` for an entry the person deleted in HealthLog. The reason travels in the code. */
    val isDeletedInHealthLog: Boolean
        get() = this is Server && status == 410 && code != null &&
            (code == deletedInHealthLogReason || code.endsWith(".$deletedInHealthLogReason"))

    /** `410` for a metric, or a span of it, the person keeps out of the sync. */
    val isExcludedFromSync: Boolean
        get() = this is Server && status == 410 && code != null && (code == excludedFromSyncReason || code.endsWith(".$excludedFromSyncReason"))

    /** Settled for good: sending the entry again gets the same answer. */
    val isFinalSyncRefusal: Boolean
        get() = isDeletedInHealthLog || isExcludedFromSync

    companion object {
        const val encryptionKeyMismatchCode = "encryption.key_mismatch"

        /** A dose of a medication kept as a record only. Sending it again gets the same answer. */
        const val medicationIntakeNotTrackedCode = "medication.intake.notTracked"
        const val medicationIntakeNotTrackedReason = "intake_not_tracked"

        /** Server 1.51: the key of this write names a dose of another medication already. Nothing was written, and the same key gets the same answer. */
        const val intakeKeyReusedCode = "medications.intake.idempotencyKey.reused"
        const val intakeKeyReusedReason = "idempotency_key_reused"

        const val deletedInHealthLogReason = "deleted_in_healthlog"
        const val excludedFromSyncReason = "excluded"

        /** The session a write belongs to is no longer the signed-in one. Names neither owner nor token. */
        val authenticatedSessionChanged: HLError = Network(Underlying.Other("authenticated session changed"))

        /** The sentence for any error, also one that is no `HLError`. */
        fun userFacingText(error: Throwable): String =
            (error as? HLError)?.userFacingDescription ?: localized("Something went wrong. Please try again.")
    }
}

package dev.healthlog.android.services

import dev.healthlog.android.models.AccountDeletionCopy
import dev.healthlog.android.models.AccountDeletionWire
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.nilIfEmpty
import dev.healthlog.android.util.queryItems
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.withQueryItems
import java.time.Instant

/** Why the sign-in at the provider failed, each with a sentence. The app shows no page of the web for it. */
sealed interface OidcErrorReason {
    data object Disabled : OidcErrorReason
    data object InvalidRequest : OidcErrorReason
    data object Failed : OidcErrorReason
    data object Denied : OidcErrorReason
    data object NoEmail : OidcErrorReason
    data object EmailUnverified : OidcErrorReason
    data object IdentityConflict : OidcErrorReason
    data object RegistrationDisabled : OidcErrorReason
    data object RateLimited : OidcErrorReason

    /** A local account has this address. It signs in once on the web first. */
    data object LinkRequired : OidcErrorReason
    data class AccountDeletionPending(val purgeAt: Instant?) : OidcErrorReason
    data class Unknown(val raw: String) : OidcErrorReason

    val localizedMessage: String
        get() = when (this) {
            is Disabled -> localized("onboarding.sso.error.disabled")
            is InvalidRequest -> localized("onboarding.sso.error.invalidRequest")
            is Failed -> localized("onboarding.sso.error.failed")
            is Denied -> localized("onboarding.sso.error.denied")
            is NoEmail -> localized("onboarding.sso.error.noEmail")
            is EmailUnverified -> localized("onboarding.sso.error.emailUnverified")
            is IdentityConflict -> localized("onboarding.sso.error.identityConflict")
            is RegistrationDisabled -> localized("onboarding.sso.error.registrationDisabled")
            is RateLimited -> localized("onboarding.sso.error.rateLimited")
            is LinkRequired -> localized("onboarding.sso.error.linkRequired")
            is AccountDeletionPending -> AccountDeletionCopy.signInRefusal(purgeAt)
            is Unknown -> localized("onboarding.sso.error.generic")
        }

    val logLabel: String
        get() = when (this) {
            is Disabled -> "oidc_disabled"
            is InvalidRequest -> "oidc_invalid_request"
            is Failed -> "oidc_failed"
            is Denied -> "oidc_denied"
            is NoEmail -> "oidc_no_email"
            is EmailUnverified -> "oidc_email_unverified"
            is IdentityConflict -> "oidc_identity_conflict"
            is RegistrationDisabled -> "oidc_registration_disabled"
            is RateLimited -> "oidc_rate_limited"
            is LinkRequired -> "oidc_link_required"
            is AccountDeletionPending -> "account_deletion_pending"
            is Unknown -> "unknown"
        }

    companion object {
        fun of(raw: String): OidcErrorReason = when (normalized(raw)) {
            "disabled" -> Disabled
            "invalid-request" -> InvalidRequest
            "failed" -> Failed
            "denied" -> Denied
            "no-email" -> NoEmail
            "email-unverified" -> EmailUnverified
            "identity-conflict" -> IdentityConflict
            "registration-disabled" -> RegistrationDisabled
            "rate-limited" -> RateLimited
            "link-required" -> LinkRequired
            "account-deletion-pending" -> AccountDeletionPending(purgeAt = null)
            else -> Unknown(raw)
        }

        /** `oidc_no_email` and the older `no-email` are the same. */
        private fun normalized(raw: String): String =
            raw.trimmingWhitespaces().lowercase().removePrefix("oidc_").removePrefix("oidc-").replace('_', '-')
    }
}

/** What `healthlog://oidc-callback?…` brought back. */
sealed interface OidcCallback {
    /** To be exchanged once. Sensitive. */
    data class Code(val code: String) : OidcCallback

    /** The account has a second factor. The ticket is sensitive. */
    data class Mfa(val ticket: String, val methods: List<MfaMethod>) : OidcCallback
    data class Error(val reason: OidcErrorReason) : OidcCallback
    data object Unrecognized : OidcCallback

    companion object {
        /** `error` counts before `code`, `code` before `mfa_ticket`. */
        fun parse(url: URL): OidcCallback {
            val items = url.queryItems
            fun value(name: String): String? = items.firstOrNull { it.first == name }?.second?.nilIfEmpty
            value("error")?.let { error ->
                val reason = OidcErrorReason.of(raw = error)
                if (reason is OidcErrorReason.AccountDeletionPending) {
                    return Error(OidcErrorReason.AccountDeletionPending(purgeAt = AccountDeletionWire.date(value("purgeAt"))))
                }
                return Error(reason)
            }
            value("code")?.let { return Code(it) }
            value("mfa_ticket")?.let { ticket ->
                val methods = value("methods").orEmpty().splitOmittingEmpty(',')
                    .mapNotNull { MfaMethod.entries.fromRawValue(it.trimmingWhitespaces()) }
                return Mfa(ticket, methods)
            }
            return Unrecognized
        }
    }
}

object OidcNativeFlow {
    /** The server knows only this one. No address of the client can take its place. */
    const val callbackScheme = "healthlog"

    fun loginURL(baseURL: URL, codeChallenge: String, returnRoute: OidcReturnRoute = OidcReturnRoute.scheme): URL? {
        val items = mutableListOf("client" to "native", "code_challenge" to codeChallenge)
        if (returnRoute is OidcReturnRoute.Https) items += OidcReturnRoute.returnQueryItem
        return baseURL.appendingPathComponent("/api/auth/oidc/login").withQueryItems(items)
    }
}

package dev.healthlog.android.services

import dev.healthlog.android.models.AuthSession
import dev.healthlog.android.models.User
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/** Trimmed, or null when nothing is left. */
internal val String.trimmedNonEmptyHint: String?
    get() = trimmingWhitespacesAndNewlines().ifEmpty { null }

@Serializable
internal data class NativeLoginResponse(
    /** A refresh answers without it. */
    val user: User? = null,
    val token: String? = null,
    val tokenExpiresAt: WireDate? = null,
    val refreshToken: String? = null,
    val refreshTokenExpiresAt: WireDate? = null,
    val sessionEndsAt: WireDate? = null,
) {
    fun asAuthSession(): AuthSession = AuthSession(
        token = token ?: throw HLError.Unknown(localized("auth.error.incompleteResponse")),
        refreshToken = refreshToken,
        refreshTokenExpiresAt = refreshTokenExpiresAt,
        sessionEndsAt = sessionEndsAt,
        user = user ?: User(id = ""),
        expiresAt = tokenExpiresAt,
    )
}

// omitted: PasskeyLoginOptionsResponse, PublicKeyCredentialRequestOptions, MfaWebauthnOptionsResponse, Options, Descriptor, WebAuthnAssertionDTO, AssertionResponse, challengeId, options, challenge, rpId, allowCredentials, userVerification, type, rawId, response, clientDataJSON, authenticatorData, signature, userHandle: passkeys, see AuthService.kt

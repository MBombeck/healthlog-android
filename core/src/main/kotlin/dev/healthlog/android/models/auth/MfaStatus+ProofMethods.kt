package dev.healthlog.android.models.auth

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull

internal object MfaStatusSerializer : HandWrittenCodable<MfaStatus>("MfaStatus") {
    override fun init(c: KeyedDecodingContainer) = MfaStatus(
        totp = c.decode<MfaStatus.Totp>("totp"),
        recoveryCodesRemaining = c.decode<Int>("recoveryCodesRemaining"),
        webauthn = c.decode<List<MfaStatus.SecurityKey>>("webauthn"),
        passkeyNudgeDismissed = c.decode<Boolean>("passkeyNudgeDismissed"),
        proofMethods = tryOrNull { c.decodeIfPresent<List<String>>("proofMethods") },
        ssoSecondFactor = tryOrNull { c.decodeIfPresent<MfaStatus.SsoSecondFactor>("ssoSecondFactor") },
    )
}

internal object SsoSecondFactorSerializer : HandWrittenCodable<MfaStatus.SsoSecondFactor>("MfaStatus.SsoSecondFactor") {
    override fun init(c: KeyedDecodingContainer) = MfaStatus.SsoSecondFactor(
        choosable = tryOrNull { c.decodeIfPresent<Boolean>("choosable") },
        askAtSsoSignIn = tryOrNull { c.decodeIfPresent<Boolean>("askAtSsoSignIn") },
    )
}

/** Without the identity provider: its proof is given in the browser. */
val MfaStatus.offeredProofMethods: List<String>?
    get() = proofMethods?.filter { it != "oidc" }

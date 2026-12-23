package dev.healthlog.android.services

import dev.healthlog.android.util.sha256
import java.security.SecureRandom
import java.util.Base64

/** PKCE (RFC 7636), S256 only. The secret stays here; the browser sees its hash. */
data class OidcPKCE(
    /** 32 random bytes as 43 characters. */
    val codeVerifier: String,
) {
    /** `base64url(SHA256(codeVerifier))` */
    val codeChallenge: String = s256Challenge(codeVerifier)

    companion object {
        fun generate(): OidcPKCE = OidcPKCE(codeVerifier = base64URLEncode(ByteArray(32).also { SecureRandom().nextBytes(it) }))

        fun s256Challenge(verifier: String): String = base64URLEncode(sha256(verifier.encodeToByteArray()))

        private fun base64URLEncode(data: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    }
}

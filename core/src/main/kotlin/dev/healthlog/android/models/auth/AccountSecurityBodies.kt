package dev.healthlog.android.models.auth

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/** `POST /api/auth/password`. The server compares the two new ones again. */
@Serializable
data class ChangePasswordBody(val currentPassword: String, val newPassword: String, val confirmPassword: String)

/** What the form can say before it asks the server. How strong a password has to be, only the server knows. */
object ChangePasswordValidation {
    enum class Failure { mismatch, incomplete }

    fun validate(current: String, new: String, confirm: String): Failure? = when {
        current.isEmpty() || new.isEmpty() || confirm.isEmpty() -> Failure.incomplete
        new != confirm -> Failure.mismatch
        else -> null
    }
}

@Serializable
data class PasskeyRenameBody(val name: String)

/** The server trims and takes 1 to 64 characters; so does the form. */
object WebAuthnKeyName {
    const val maxLength = 64
    fun normalized(raw: String): String = raw.trimmingWhitespacesAndNewlines().prefixCharacters(maxLength)
    fun isValid(raw: String): Boolean = normalized(raw).isNotEmpty()
}

/** Every change to the second factor, and which of them a password alone cannot prove. */
enum class MfaManagementOperation(override val rawValue: String) : RawRepresentable {
    totpSetup("totpSetup"),
    totpConfirm("totpConfirm"),
    totpDisable("totpDisable"),
    recoveryRegenerate("recoveryRegenerate"),
    securityKeyRename("securityKeyRename"),
    securityKeyRemove("securityKeyRemove"),
    ;

    /** What weakens the account needs a factor, not the password. */
    val requiresFreshFactor: Boolean
        get() = when (this) {
            totpDisable, recoveryRegenerate, securityKeyRemove -> true
            totpSetup, totpConfirm, securityKeyRename -> false
        }
    val acceptedMethods: List<StepUpMethod>
        get() = StepUpMethod.entries.filter { !requiresFreshFactor || it.satisfiesFreshFactor }

    /** Setting up an authenticator beside a factor that exists. */
    val requiresFreshFactorIfEnrolled: Boolean
        get() = this == totpSetup

    fun requiresFreshFactor(accountHasSecondFactor: Boolean): Boolean = requiresFreshFactor || (requiresFreshFactorIfEnrolled && accountHasSecondFactor)
}

enum class StepUpMethod(override val rawValue: String) : RawRepresentable {
    password("password"),
    totp("totp"),
    webauthn("webauthn"),
    passkey("passkey"),
    ;

    val satisfiesFreshFactor: Boolean
        get() = this != password
}

/** The body of `POST /api/auth/step-up`: the proof, in one of its forms. */
@Serializable(with = StepUpMintBodySerializer::class)
sealed interface StepUpMintBody {
    data class Password(val password: String) : StepUpMintBody
    data class Totp(val code: String) : StepUpMintBody
}

internal object StepUpMintBodySerializer : HandWrittenCodable<StepUpMintBody>("StepUpMintBody") {
    override fun init(c: KeyedDecodingContainer): StepUpMintBody = error("only written")

    override fun encode(value: StepUpMintBody, c: KeyedEncodingContainer) = when (value) {
        is StepUpMintBody.Password -> {
            c.encode(StepUpMethod.password.rawValue, "method")
            c.encode(value.password, "password")
        }
        is StepUpMintBody.Totp -> {
            c.encode(StepUpMethod.totp.rawValue, "method")
            c.encode(value.code, "code")
        }
    }
}

@Serializable
data class StepUpMintResponse(
    val elevation: String,
    val expiresAt: String,
    val expiresInSeconds: Int,
    val method: String,
    val satisfiesFreshFactor: Boolean,
)

/** `GET /api/auth/me/mfa`. */
@Serializable(with = MfaStatusSerializer::class)
data class MfaStatus(
    val totp: Totp,
    val recoveryCodesRemaining: Int,
    val webauthn: List<SecurityKey>,
    val passkeyNudgeDismissed: Boolean,
    /** Which proofs this account can give. A server that does not say so has them all. */
    val proofMethods: List<String>? = null,
    val ssoSecondFactor: SsoSecondFactor? = null,
) {
    @Serializable
    data class Totp(val enabled: Boolean)

    @Serializable
    data class SecurityKey(val id: String, val name: String, val createdAt: String? = null, val lastUsedAt: String? = null)

    @Serializable(with = SsoSecondFactorSerializer::class)
    data class SsoSecondFactor(val choosable: Boolean?, val askAtSsoSignIn: Boolean?)
}

@Serializable
data class TotpSetupResponse(val otpauthUri: String, val totpSecret: String)

@Serializable
data class TotpConfirmRequestBody(val code: String)

@Serializable
data class TotpConfirmResponse(val enabled: Boolean, val recoveryCodes: List<String>, val recoveryCodesRemaining: Int)

@Serializable
data class MfaDisableRequestBody(val code: String, val method: String) {
    constructor(code: String, method: Method) : this(code, method.rawValue)

    enum class Method(override val rawValue: String) : RawRepresentable {
        totp("totp"),
        recovery("recovery"),
    }
}

@Serializable
data class RecoveryRegenerateResponse(val recoveryCodes: List<String>, val recoveryCodesRemaining: Int)

// inlined: SecurityHTTPHeader, stepUp: services/APIRequest.kt
// inlined: SecurityStepUp, errorCodePrefix, mfaNotEnrolledCode, isRequired, isMfaNotEnrolled, consumesElevation, proofFamilyPrefixes, isProofFamily, isProofRefusal, asksForProof, meta, errorCode: services/APIClient+CredentialCheck.kt in :data, beside the reading of a refusal
// omitted: StepUpCeremony, mintMethod, StepUpOptionsRequestBody, WebAuthnAssertionCredential, StepUpOptionsResponse, response, clientDataJSON, authenticatorData, signature, userHandle, challenge, rpId, allowCredentials, challengeId, options: a passkey works in this app only if the domain of the server names it, and every server here has a domain of its own; the browser asks for it instead
// omitted: Options, rawId, type: the bodies of a passkey, which is used in the browser

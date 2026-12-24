package dev.healthlog.android.services

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.jsonObject
import dev.healthlog.android.util.stringValue
import kotlinx.serialization.json.JsonObject

/** Which 401 is an answer to what was entered, and not the end of the session. */
internal fun APIClient.Companion.surfaces401(path: String, body: ByteArray): Boolean =
    preserves401Body(path) || SecurityStepUp.isProofRefusal(body) || isCredentialCheckRefusal(path, body)

internal fun APIClient.Companion.isCredentialCheckRefusal(path: String, body: ByteArray): Boolean {
    if (path !in credentialCheckPaths) return false
    val code = errorCode(body) ?: return true
    return code !in sessionRefusalCodes
}

/** Routes that check a credential in the body. */
internal val APIClient.Companion.credentialCheckPaths: Set<String>
    get() = setOf("/api/auth/password")

/** These codes speak about the bearer. */
internal val APIClient.Companion.sessionRefusalCodes: Set<String>
    get() = setOf(
        "auth.missing",
        "auth.token.expired",
        "auth.token.invalid",
    )

/** Final: without a refresh token nothing renews the bearer. */
internal fun APIClient.Companion.isUnrenewableSessionRefusal(refusalCode: String?, hasRefreshToken: Boolean): Boolean =
    !hasRefreshToken && refusalCode in sessionRefusalCodes

/** `meta.errorCode`, else the older one at the top. */
internal fun APIClient.Companion.errorCode(body: ByteArray): String? {
    if (body.isEmpty()) return null
    val root = jsonObject(with = body) ?: return null
    return (root["meta"] as? JsonObject)?.get("errorCode").stringValue ?: root["errorCode"].stringValue
}

/** "Prove that it is you": the bearer was accepted, the action wants more. Swift declares it in `AccountSecurityBodies.swift`. */
object SecurityStepUp {
    private val proofFamilyPrefixes = listOf("auth.stepup.", "auth.reproof.")

    fun isProofFamily(code: String?): Boolean = code != null && proofFamilyPrefixes.any { code.startsWith(it) }

    fun isProofRefusal(body: ByteArray): Boolean = isProofFamily(APIClient.errorCode(body))

    private const val errorCodePrefix = "auth.stepup"
    private const val mfaNotEnrolledCode = "auth.stepup.mfa_not_enrolled"

    fun isRequired(error: HLError): Boolean = error is HLError.Server && error.status == 401 && error.code?.startsWith(errorCodePrefix) == true

    fun isMfaNotEnrolled(error: HLError): Boolean = error is HLError.Server && error.status == 401 && error.code == mfaNotEnrolledCode

    /** The server spent the proof although it refused. Any other failure leaves it good. */
    fun consumesElevation(error: Throwable): Boolean = error is HLError && isRequired(error)

    /** Whether a new proof would help. An account without a second factor cannot give one. */
    fun asksForProof(error: Throwable): Boolean = error is HLError.Server && isProofFamily(error.code) && error.code != mfaNotEnrolledCode
}

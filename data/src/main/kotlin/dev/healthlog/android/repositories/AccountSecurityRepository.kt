package dev.healthlog.android.repositories

import dev.healthlog.android.models.APIEnvelope
import dev.healthlog.android.models.AuthSession
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.auth.ChangePasswordBody
import dev.healthlog.android.models.auth.MfaDisableRequestBody
import dev.healthlog.android.models.auth.MfaStatus
import dev.healthlog.android.models.auth.PasskeyRenameBody
import dev.healthlog.android.models.auth.RecoveryRegenerateResponse
import dev.healthlog.android.models.auth.StepUpMintBody
import dev.healthlog.android.models.auth.StepUpMintResponse
import dev.healthlog.android.models.auth.TotpConfirmRequestBody
import dev.healthlog.android.models.auth.TotpConfirmResponse
import dev.healthlog.android.models.auth.TotpSetupResponse
import dev.healthlog.android.models.auth.WebAuthnKeyName
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.NativeLoginResponse
import dev.healthlog.android.services.SecurityHTTPHeader
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.builtins.ByteArraySerializer

/** Password, second factor and security keys. Nothing here is ever sent twice: each request spends something. */
class AccountSecurityRepository(private val api: APIClientProtocol) {
    /** The new pair of tokens, where the server hands one out: the change ends every session, also this one. */
    suspend fun changePassword(current: String, new: String, confirm: String): AuthSession? {
        val body = encodeJSON(ChangePasswordBody(currentPassword = current, newPassword = new, confirmPassword = confirm))
        val req = APIRequest(ByteArraySerializer(), HTTPMethod.post, "/api/auth/password", body = body, maxRetries = 0, failFast = true)
        val (data, _) = api.download(req)
        return rotatedSession(`in` = data)
    }

    suspend fun serverVersion(): ServerVersionInfo = api.fetchServerVersion()

    suspend fun mfaStatus(): MfaStatus = api.send(APIRequest<MfaStatus>(HTTPMethod.get, "/api/auth/me/mfa", maxRetries = 0, failFast = true))

    suspend fun stepUpMint(body: StepUpMintBody): StepUpMintResponse =
        api.send(APIRequest.post<StepUpMintResponse, StepUpMintBody>("/api/auth/step-up", body, maxRetries = 0, failFast = true))

    suspend fun totpSetup(elevation: String): TotpSetupResponse = api.send(elevated(HTTPMethod.post, "/api/auth/me/mfa/totp/setup", elevation))

    suspend fun totpConfirm(code: String, elevation: String): TotpConfirmResponse =
        api.send(elevated(HTTPMethod.post, "/api/auth/me/mfa/totp/confirm", elevation, encodeJSON(TotpConfirmRequestBody(code))))

    suspend fun disableTotp(code: String, method: MfaDisableRequestBody.Method, elevation: String) =
        api.sendVoid(elevated<EmptyPayload>(HTTPMethod.post, "/api/auth/me/mfa/disable", elevation, encodeJSON(MfaDisableRequestBody(code, method))))

    suspend fun regenerateRecoveryCodes(elevation: String): RecoveryRegenerateResponse =
        api.send(elevated(HTTPMethod.post, "/api/auth/me/mfa/recovery-codes/regenerate", elevation))

    suspend fun renameSecurityKey(id: String, name: String, elevation: String) = api.sendVoid(
        elevated<EmptyPayload>(HTTPMethod.patch, "/api/auth/me/mfa/webauthn/$id", elevation, encodeJSON(PasskeyRenameBody(WebAuthnKeyName.normalized(name)))),
    )

    suspend fun deleteSecurityKey(id: String, elevation: String) =
        api.sendVoid(elevated<EmptyPayload>(HTTPMethod.delete, "/api/auth/me/mfa/webauthn/$id", elevation))

    private inline fun <reified Response : Any> elevated(method: HTTPMethod, path: String, elevation: String, body: ByteArray? = null) = APIRequest<Response>(
        method, path, body = body, extraHeaders = mapOf(SecurityHTTPHeader.stepUp to elevation), maxRetries = 0, failFast = true,
    )

    companion object {
        internal fun rotatedSession(`in`: ByteArray): AuthSession? {
            val text = `in`.decodeToString()
            val payload = tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(NativeLoginResponse.serializer()), text) }?.data
                ?: tryOrNull { hlJson.decodeFromString(NativeLoginResponse.serializer(), text) }
            return payload?.takeIf { !it.token.isNullOrEmpty() }?.let { tryOrNull { it.asAuthSession() } }
        }
    }
}

// omitted: stepUpOptions, /api/auth/step-up/options: the question for a passkey, which the browser asks here, see AccountSecurityBodies.kt

package dev.healthlog.android.services

import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.AccountDeletionReceipt
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.services.ai.BYOProviderID
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ByteArraySerializer

@Serializable
private data class ConfirmBody(val confirm: String)

@Serializable
private data class PrivacySummary(val retention: Retention? = null) {
    @Serializable
    data class Retention(val accountDeletionGraceDays: Int? = null)
}

/** Sent once and never again: a second attempt would meet an account that is gone. */
suspend fun AuthService.deleteAccount(): AccountDeletionReceipt {
    val deleteReq = APIRequest(
        ByteArraySerializer(), HTTPMethod.delete, "/api/settings/account", body = encodeJSON(ConfirmBody("DELETE_ACCOUNT")), maxRetries = 0,
    )
    val previousUserID = keychain.getString(KeychainKey.userID)
    val (responseBody, _) = api.download(deleteReq)
    invalidateAndWipeDeletedAccountCredentials()
    onLogoutCleanup?.invoke(previousUserID)
    return AccountDeletionReceipt.parse(responseBody)
}

/** How many days a deleted account stays locked before it is erased. Null when the server does not say. */
suspend fun AuthService.accountDeletionGraceDays(): Int? {
    val req = APIRequest<PrivacySummary>(HTTPMethod.get, "/api/settings/privacy-summary", maxRetries = 0, failFast = true)
    return tryOrNull { api.send(req) }?.retention?.accountDeletionGraceDays?.takeIf { it >= 0 }
}

/** Every consent and every "no" to an AI. */
private val aiConsentKeys: List<String> = AIProvider.entries.flatMap { listOf(AIConsentStore.keyPrefix + it.rawValue, AIConsentStore.declinedKeyPrefix + it.rawValue) } +
    BYOProviderID.entries.map { AIConsentStore.byoKeyPrefix + it.rawValue } + listOf(AIConsentStore.serverManagedScope, AIConsentStore.serverManagedDeclinedKey)

/** A key that would not go takes all others with it: nothing of a deleted account may stay. */
internal fun wipeDeletedAccountKeychain(using: KeychainStoring) {
    val keys = listOf(
        KeychainKey.authToken, KeychainKey.refreshToken, KeychainKey.refreshTokenExpiresAt, KeychainKey.refreshTokenExpiryStalled,
        KeychainKey.accessTokenExpiresAt, KeychainKey.credentialHostFingerprint, KeychainKey.userID, KeychainKey.userDisplayName,
        KeychainKey.deviceID, KeychainKey.lastSessionUserID,
    ) + aiConsentKeys
    val failed = keys.count { tryOrNull { using.remove(it) } == null }
    if (failed == 0) return
    HLLog.security.error("Account-deletion targeted Keychain wipe failed; attempting service-wide fail-closed wipe.")
    if (tryOrNull { using.removeAll() } == null) {
        HLLog.security.error("Account-deletion service-wide Keychain wipe failed; local credentials may remain on device")
    }
}

/**
 * Whether the account behind the stored session still exists. No server says that it is gone: a 401 is the same one as
 * after "sign out everywhere", and a device without a session cannot ask.
 */
enum class AccountProbeOutcome { exists, gone, inconclusive }

suspend fun AuthService.probeAccountStatus(): AccountProbeOutcome {
    if (!isAuthenticated) return AccountProbeOutcome.inconclusive
    val req = APIRequest<EmptyPayload>(HTTPMethod.get, "/api/auth/me", maxRetries = 0, failFast = true)
    return try {
        api.sendVoid(req)
        AccountProbeOutcome.exists
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        HLLog.auth.info("Account probe without a verdict: ${(error as? HLError)?.logLabel}")
        AccountProbeOutcome.inconclusive
    }
}

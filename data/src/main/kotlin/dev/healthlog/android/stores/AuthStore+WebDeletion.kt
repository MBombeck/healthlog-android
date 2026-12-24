package dev.healthlog.android.stores

import dev.healthlog.android.services.AccountProbeOutcome
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.probeAccountStatus
import dev.healthlog.android.util.HLClock

/*
 * An account with a security key is deleted in the browser. The app notes that
 * someone went there, and looks on the way back whether the account is gone.
 */

private const val pendingWebDeletionKey = "auth.pendingWebDeletion"
private const val pendingWebDeletionOwnerKey = "auth.pendingWebDeletion.owner"
private const val pendingWebDeletionArmedAtKey = "auth.pendingWebDeletion.armedAt"

/** Seconds. After a day nobody comes back from that page any more. */
internal const val pendingWebDeletionLifetime = 24.0 * 60 * 60

private fun nowInSeconds(): Double = HLClock.now().toEpochMilli() / 1000.0

val AuthStore.hasPendingWebDeletion: Boolean
    get() {
        if (!defaults.bool(forKey = pendingWebDeletionKey)) return false
        val now = nowInSeconds()
        if (!defaults.contains(pendingWebDeletionArmedAtKey)) {
            defaults.set(now, forKey = pendingWebDeletionArmedAtKey)
            return true
        }
        if (now - defaults.double(forKey = pendingWebDeletionArmedAtKey) >= pendingWebDeletionLifetime) {
            clearPendingWebDeletion()
            return false
        }
        return true
    }

fun AuthStore.markPendingWebDeletion() {
    defaults.set(true, forKey = pendingWebDeletionKey)
    defaults.set(nowInSeconds(), forKey = pendingWebDeletionArmedAtKey)
    defaults.set(keychain.getString(KeychainKey.userID), forKey = pendingWebDeletionOwnerKey)
}

fun AuthStore.clearPendingWebDeletion() {
    for (key in listOf(pendingWebDeletionKey, pendingWebDeletionOwnerKey, pendingWebDeletionArmedAtKey)) defaults.removeObject(forKey = key)
}

private fun AuthStore.clearPendingWebDeletion(ifOwnedBy: String?) {
    if (defaults.string(forKey = pendingWebDeletionOwnerKey) == ifOwnedBy) clearPendingWebDeletion()
}

/** Part of every return to the app. Everything is looked at again after the server has answered: a sign-in may have come in between. */
suspend fun AuthStore.reconcilePendingWebDeletion() {
    if (!hasPendingWebDeletion || !beginDeletedAccountTransition()) return
    try {
        if (!hasPendingWebDeletion) return
        val pendingOwner = defaults.string(forKey = pendingWebDeletionOwnerKey)
        val capturedOwner = keychain.getString(KeychainKey.userID)
        val capturedGeneration = authSessionGeneration
        if (pendingOwner != null && capturedOwner != null && pendingOwner != capturedOwner) {
            clearPendingWebDeletion(ifOwnedBy = pendingOwner)
            return
        }
        val outcome = auth.probeAccountStatus()
        val sameBoundary = hasPendingWebDeletion && defaults.string(forKey = pendingWebDeletionOwnerKey) == pendingOwner &&
            authSessionGeneration == capturedGeneration && keychain.getString(KeychainKey.userID) == capturedOwner
        if (!sameBoundary) {
            clearPendingWebDeletion(ifOwnedBy = pendingOwner)
            return
        }
        when (outcome) {
            AccountProbeOutcome.gone -> {
                invalidateAuthenticatedSession()
                auth.invalidateAndWipeDeletedAccountCredentials()
                clearPendingWebDeletion(ifOwnedBy = pendingOwner)
                runDeletedAccountOwnerCleanup(previousOwner = pendingOwner ?: capturedOwner)
                localCleanupHook?.invoke()
                completeDeletedAccountBoundary()
                HLLog.auth.warning("Web-deletion return detected, the account is gone and the device is wiped.")
            }
            AccountProbeOutcome.exists, AccountProbeOutcome.inconclusive -> Unit
        }
    } finally {
        finishDeletedAccountTransition()
    }
}

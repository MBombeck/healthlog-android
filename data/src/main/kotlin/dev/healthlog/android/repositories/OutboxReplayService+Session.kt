package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.RequestOwnerBinding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Whether a pass may send at all. */
class OutboxReplaySessionGate(val admitsPass: suspend () -> Boolean) {
    companion object {
        /** Seconds before its end in which a bearer counts as expired. */
        internal const val expiryMargin = 60.0

        /** There is a bearer; one that ran out is renewed first. */
        fun live(
            keychain: KeychainStoring,
            now: () -> Instant = { HLClock.now() },
            isHeld: suspend () -> Boolean = { false },
            refresh: suspend () -> Unit,
        ): OutboxReplaySessionGate = OutboxReplaySessionGate(
            admitsPass = pass@{
                if (keychain.getString(KeychainKey.authToken).isNullOrEmpty() || isHeld()) return@pass false
                if (isExpired(keychain.getString(KeychainKey.accessTokenExpiresAt), now())) refresh()
                !keychain.getString(KeychainKey.authToken).isNullOrEmpty()
            },
        )

        /** Nothing stored, or nothing readable: nobody says that it is over. */
        internal fun isExpired(stored: String?, now: Instant): Boolean {
            val date = stored?.let(::iso8601WithFractional) ?: return false
            return now.addingTimeInterval(expiryMargin) >= date
        }
    }
}

/** Only while the account that wrote the row is signed in, and every request of it is bound to that account. */
internal suspend fun OutboxReplayService.dispatchBoundToOwner(op: OutboxQueue.Operation): String? {
    // Taken back or changed since the snapshot. The next pass reads the queue again.
    if (!outbox.beginReplaySend(op.id)) throw HLError.Canceled
    try {
        return dispatchClaimed(op)
    } finally {
        withContext(NonCancellable) { outbox.endReplaySend(op.id) }
    }
}

private suspend fun OutboxReplayService.dispatchClaimed(op: OutboxQueue.Operation): String? {
    val owner = RequestOwnerBinding.canonical(op.ownerUserID) ?: return dispatch(op)
    if (RequestOwnerBinding.canonical(currentUserProvider()) != owner) throw HLError.authenticatedSessionChanged
    return withContext(RequestOwnerBinding(owner)) { dispatch(op) }
}

internal fun OutboxReplayService.Companion.isSessionTransition(error: Throwable): Boolean = (error as? HLError)?.isAuthenticationHold ?: false

/** Noted, not counted: a write must not grow old over a session that was not there. */
internal suspend fun OutboxReplayService.onSessionTransition(op: OutboxQueue.Operation) {
    tryOrNull { outbox.touchAttempt(op.id, lastError = OutboxReplayService.lastErrorKeepingUnconfirmed(op, "authentication hold")) }
    HLLog.outbox.info("Op ${op.kind.rawValue} held for the session, attempt not counted")
}

/** The rows of the account start over, then they go out. */
suspend fun OutboxReplayService.runAfterSignIn() {
    RequestOwnerBinding.canonical(currentUserProvider())?.let { owner ->
        val reset = tryOrNull { outbox.resetAttempts(ownedBy = owner) } ?: 0
        if (reset > 0) HLLog.outbox.info("sign-in: $reset row(s) start their attempt budget again")
    }
    runOnce()
}

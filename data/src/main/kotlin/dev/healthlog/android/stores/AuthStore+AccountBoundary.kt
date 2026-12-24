package dev.healthlog.android.stores

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * One at a time: a sign-in never begins before the last account is wiped.
 * Main thread only, like the store.
 */
internal class AuthAccountBoundaryTransition {
    enum class Owner { authentication, deletedAccount }

    private class Waiter(val owner: Owner, val continuation: CancellableContinuation<Boolean>)

    private var owner: Owner? = null
    private val waiters = ArrayDeque<Waiter>()

    val deletionOwnsTransition: Boolean
        get() = owner == Owner.deletedAccount
    val isIdle: Boolean
        get() = owner == null && waiters.isEmpty()

    /** Whoever is cancelled while waiting never gets it. */
    suspend fun acquireOwnership(requestedOwner: Owner): Boolean {
        if (owner == null) {
            owner = requestedOwner
            return true
        }
        return suspendCancellableCoroutine { waiters += Waiter(requestedOwner, it) }
    }

    fun release(releasingOwner: Owner) {
        check(owner == releasingOwner) { "account-boundary transition released by a non-owner" }
        owner = null
        while (true) {
            val next = waiters.removeFirstOrNull() ?: return
            if (!next.continuation.isActive) continue
            owner = next.owner
            next.continuation.resume(true)
            return
        }
    }
}

/** The last sign-out finishes its word to the server first. */
internal suspend fun AuthStore.beginAuthenticationTransition(): Boolean {
    if (!accountBoundaryTransition.acquireOwnership(AuthAccountBoundaryTransition.Owner.authentication)) return false
    auth.revokeTask?.join()
    return true
}

internal fun AuthStore.finishAuthenticationTransition() =
    accountBoundaryTransition.release(AuthAccountBoundaryTransition.Owner.authentication)

internal suspend fun AuthStore.beginDeletedAccountTransition(): Boolean =
    accountBoundaryTransition.acquireOwnership(AuthAccountBoundaryTransition.Owner.deletedAccount)

internal fun AuthStore.finishDeletedAccountTransition() =
    accountBoundaryTransition.release(AuthAccountBoundaryTransition.Owner.deletedAccount)

internal val AuthStore.deletionOwnsAccountBoundary: Boolean
    get() = accountBoundaryTransition.deletionOwnsTransition

// omitted: acquire, cancel: the continuation of a cancelled coroutine knows it by itself
// omitted: id, cancellation, isCancelled: a cancelled coroutine knows it by itself

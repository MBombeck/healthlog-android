package dev.healthlog.android.stores

import dev.healthlog.android.repositories.runAfterSignIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Joins every end of a session to the one wipe, and every beginning to the outbox. */
internal fun AppContainer.wireLogoutHooks() {
    unauthorizedRef.set {
        // Called by a request, on whatever thread it runs. The stores live on the main one.
        withContext(Dispatchers.Main) {
            if (!authStore.shouldBeginUnauthorizedTeardown()) {
                // A late answer to a session that is over. The next session has to be able to end.
                unauthorizedRef.reset()
                return@withContext
            }
            performFullLocalLogout(LogoutReason.tokenExpired)
            // Last, so no sign-in page is there before the wipe is done.
            authStore.handleUnauthorized()
        }
    }
    authStore.onPostLogoutHook = { performFullLocalLogout(LogoutReason.userInitiated) }
    authStore.onSignedInHook = {
        coroutineScope {
            launch { outboxReplay.runAfterSignIn() }
            launch { refreshServerCapabilitiesAfterSignIn() }
        }
    }
}

// omitted: authenticatedSessionBoundaryHooks: AuthStore opens and closes the session itself
// omitted: OwnerPartitionCleanup, Work, install, run: `setOnLogoutCleanup`, for the anchors of the health data
// omitted: restoreHealthSyncSwitchesAfterSignIn: the switches of the health data an account had on, with the sync module
// omitted: onDemoEnd, endDemo: the demonstration, with its own package
// omitted: wireReplayAfterSignIn: stands in `onSignedInHook` above

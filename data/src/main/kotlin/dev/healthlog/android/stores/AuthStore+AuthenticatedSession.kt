package dev.healthlog.android.stores

import dev.healthlog.android.services.AuthenticatedSessionLease

/** Called by the phase of the store and by nobody else. */
internal fun AuthStore.activateAuthenticatedSession(ownerID: String): AuthenticatedSessionLease? =
    authenticatedSessionRegistry.activate(ownerID = ownerID)

internal fun AuthStore.captureAuthenticatedSession(ownerID: String): AuthenticatedSessionLease? =
    authenticatedSessionRegistry.capture(ownerID = ownerID)

internal fun AuthStore.invalidateAuthenticatedSession() = authenticatedSessionRegistry.invalidate()

// omitted: awaitAuthenticatedSessionQuiescence: empty on iOS

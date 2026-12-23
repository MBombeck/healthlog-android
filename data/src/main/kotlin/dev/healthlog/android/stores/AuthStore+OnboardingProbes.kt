package dev.healthlog.android.stores

import dev.healthlog.android.services.OidcStatus
import dev.healthlog.android.services.RegistrationStatus
import dev.healthlog.android.services.registrationStatus

/** Whether this server offers the sign-in through the browser. From `AuthStepFormVisibility.swift`. */
enum class WebLoginAvailability {
    /** Being asked. Not the same as "no". */
    probing,
    available,
    unavailable,
}

suspend fun AuthStore.isRegistrationEnabled(): Boolean = auth.registrationEnabled()

/** Also says whether the first account of a server needs the setup token. */
suspend fun AuthStore.fetchRegistrationStatus(): RegistrationStatus = auth.registrationStatus()

suspend fun AuthStore.fetchOidcStatus(): OidcStatus = auth.oidcStatus()

suspend fun AuthStore.isWebLoginAvailable(): Boolean = auth.webLoginAvailable()

suspend fun AuthStore.webLoginAvailability(): WebLoginAvailability =
    if (isWebLoginAvailable()) WebLoginAvailability.available else WebLoginAvailability.unavailable

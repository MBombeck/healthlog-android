package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.WebLoginAvailability

// WebLoginAvailability stands in AuthStore+OnboardingProbes.kt of :data.

/** The one rule that decides what the sign-in step shows. Built anew from what is known at the moment. */
data class AuthStepFormVisibility(
    /** Passkeys and passwords of this server cannot be used in the app, so the browser is the way in. */
    val prefersWebHandoff: Boolean,
    val availability: WebLoginAvailability,
    /** The password form was opened, by the link or by a browser that led nowhere. */
    val latched: Boolean,
    val passkeySupported: Boolean = false,
) {
    val showsWebHandoffCTA: Boolean
        get() = prefersWebHandoff && availability == WebLoginAvailability.available

    val showsPasskeyCTA: Boolean
        get() = !showsWebHandoffCTA && passkeySupported

    /** Next to the browser the form is the second way and stays closed. Everywhere else it is the only one. */
    val showsEmailSection: Boolean
        get() = if (showsWebHandoffCTA) latched else true

    /**
     * Whether a form that appears may stay open. Not while the question about
     * the browser is under way: its answer would find the form open already,
     * and the link "with a password instead" would do nothing.
     */
    val mayLatchOnAppear: Boolean
        get() = !prefersWebHandoff || availability == WebLoginAvailability.unavailable

    companion object {
        /** Only somebody who opened the form wants the keyboard. */
        fun revealCarriesFocus(wasShowing: Boolean): Boolean = !wasShowing
    }
}

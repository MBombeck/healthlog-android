package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized

/** From `AuthStore+PasskeyLoginFailure.swift`: the sentence of an error on the sign-in, where nothing is stored that could be shown instead. */
val HLError.signInFacingDescription: String
    get() = when {
        this is HLError.Offline -> localized("auth.error.unreachable")
        this is HLError.Network && underlying != HLError.Underlying.Timeout -> localized("auth.error.unreachable")
        // Already worded for the sign-in.
        this is HLError.Unknown && detail.isNotEmpty() -> detail
        else -> userFacingDescription
    }

package dev.healthlog.android.stores

import dev.healthlog.android.models.auth.offeredProofMethods

/**
 * Which proofs the app can ask for. A passkey is never among them here: it
 * needs a domain that names this app, and every server has its own. The page
 * then leads to the browser, as iOS does for an account that has nothing else.
 */
data class StepUpArms(val totp: Boolean, val password: Boolean, val passkey: Boolean = false) {
    constructor(requiresFresh: Boolean, hasTotp: Boolean, proofMethods: List<String>?) : this(
        totp = hasTotp && offers("totp", proofMethods),
        password = !requiresFresh && offers("password", proofMethods),
    )

    val nothingInApp: Boolean
        get() = !passkey && !totp && !password

    private companion object {
        fun offers(method: String, proofMethods: List<String>?): Boolean = proofMethods?.contains(method) ?: true
    }
}

val AccountSecurityStore.offeredProofMethods: List<String>?
    get() = (twoFactor as? AccountSecurityStore.TwoFactorState.Loaded)?.status?.offeredProofMethods

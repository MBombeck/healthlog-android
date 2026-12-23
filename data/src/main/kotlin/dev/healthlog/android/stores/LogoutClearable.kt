package dev.healthlog.android.stores

/**
 * A store that holds something of the signed-in account.
 *
 * `clearOnLogout()` puts every field back to what a new instance has, cancels
 * what is still running and may be called twice. The logout cascade calls it.
 *
 * Swift adds the conformance to each store in one file. Kotlin cannot, so it
 * stands on the class: `class MedicationsStore : LogoutClearable`. The
 * account-wipe guard finds a store without it.
 */
interface LogoutClearable {
    fun clearOnLogout()
}

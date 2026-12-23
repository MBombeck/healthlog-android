package dev.healthlog.android.services

import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** Which doors this server opens, asked before anyone signs in. */
class OidcStatus(val enabled: Boolean, buttonLabel: String? = null, val only: Boolean = false) {
    /** An empty label means none. */
    val buttonLabel: String? = buttonLabel?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    /** `only` alone says nothing: the server reads it without looking whether there is a provider. */
    val hidesPasswordAffordances: Boolean
        get() = enabled && only

    override fun equals(other: Any?): Boolean =
        other is OidcStatus && enabled == other.enabled && buttonLabel == other.buttonLabel && only == other.only

    override fun hashCode(): Int = listOf(enabled, buttonLabel, only).hashCode()

    companion object {
        /** The question was not answered: hide nothing. */
        val unknown = OidcStatus(enabled = true, buttonLabel = null, only = false)
    }
}

package dev.healthlog.android.screens.settings

import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized

/**
 * The sentence for an action that failed, the same for every source. The
 * server words its refusals in English and each source has codes of its own
 * for the same few things. A person needs to know which it was: the details
 * were refused, the service is silent, it was too soon, or the address cannot
 * be used. The words of the server are never shown.
 */
object ConnectionErrorText {
    enum class Cause {
        refused,
        unreachable,
        tooSoon,
        address,
        privateAddress,

        /** What was entered was refused, and the server did not say why. */
        checkEntries,
        declined,
    }

    private val causes = mapOf(
        "credentials_rejected" to Cause.refused,
        "not_configured" to Cause.refused,
        "garmin.key_refused" to Cause.refused,
        "dawarich.credentials_rejected" to Cause.refused,
        "connection_failed" to Cause.unreachable,
        "timeout" to Cause.unreachable,
        "upstream_error" to Cause.unreachable,
        "upstream_invalid_json" to Cause.unreachable,
        "garmin.unreachable" to Cause.unreachable,
        "dawarich.unreachable" to Cause.unreachable,
        "rate_limited" to Cause.tooSoon,
        "rate_limited_self" to Cause.tooSoon,
        "garmin.rate_limited" to Cause.tooSoon,
        "dawarich.rate_limited" to Cause.tooSoon,
        "dawarich.invalid" to Cause.address,
        "dawarich.home_place_unknown" to Cause.declined,
        "private_origin_not_approved" to Cause.privateAddress,
        "url_not_public" to Cause.privateAddress,
    )

    fun cause(of: HLError): Cause? = when (of) {
        is HLError.RateLimited -> Cause.tooSoon
        is HLError.Server -> causes[of.code] ?: when (of.status) {
            422 -> Cause.checkEntries
            in 400..499 -> Cause.declined
            else -> null
        }
        else -> null
    }

    fun sentence(`for`: HLError, provider: ConnectionProvider): String {
        val name = provider.displayName
        return when (cause(of = `for`)) {
            Cause.refused -> localized("connection.error.refused %@", name)
            Cause.unreachable -> localized("connection.error.unreachable %@", name)
            Cause.tooSoon -> localized("connection.error.tooSoon")
            Cause.address -> localized("connection.error.address %@", name)
            Cause.privateAddress -> localized("connection.error.privateAddress %@", name)
            Cause.checkEntries -> localized("connection.error.checkEntries %@", name)
            Cause.declined -> localized("The server didn't accept this. Please check your entry and try again.")
            null -> `for`.userFacingDescription
        }
    }
}

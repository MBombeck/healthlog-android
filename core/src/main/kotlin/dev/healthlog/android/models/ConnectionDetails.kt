package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * What a person enters to connect a source without a sign-in. It goes to the
 * server once, which stores it encrypted and never sends it back. It describes
 * itself without its content, so no line of a log can carry the key.
 */
class ConnectionDetails(
    val address: String = "",
    val key: String = "",
    /** Null: the person does not know. */
    val validityDays: Int? = null,
    val region: Region = Region.global,
) {
    /** The two services of Garmin. A key for one means nothing to the other. */
    enum class Region(override val rawValue: String) : RawRepresentable { global("global"), china("china") }

    constructor(draft: ConnectionDraft, key: String) : this(draft.address, key, draft.validityDays, draft.region)

    /** Without the spaces and line breaks a copy brings along. */
    val trimmed: ConnectionDetails
        get() = ConnectionDetails(address.trimmingWhitespacesAndNewlines(), key.trimmingWhitespacesAndNewlines(), validityDays, region)

    fun isComplete(`for`: ConnectionProvider): Boolean {
        val entered = trimmed
        return `for`.fields.all { field ->
            when (field) {
                ConnectionProvider.Field.Address -> entered.address.isNotEmpty()
                is ConnectionProvider.Field.Key -> field.isOptional || entered.key.isNotEmpty()
                ConnectionProvider.Field.Validity, ConnectionProvider.Field.Region -> true
            }
        }
    }

    override fun toString(): String = "ConnectionDetails(withheld)"

    companion object {
        /** What Garmin Connect offers for a key, in days. */
        val validityChoices = listOf(30, 90, 180, 365)
    }
}

/** What was typed into the forms of a connection that is no secret, kept by the store until it is saved. A key and a client secret have no field here on purpose. */
data class ConnectionDraft(
    val address: String = "",
    val validityDays: Int? = null,
    val region: ConnectionDetails.Region = ConnectionDetails.Region.global,
    val clientID: String = "",
) {
    val isEmpty: Boolean
        get() = this == ConnectionDraft()
}

// inlined: description, debugDescription, customMirror, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable: toString, and no data class that would print its fields

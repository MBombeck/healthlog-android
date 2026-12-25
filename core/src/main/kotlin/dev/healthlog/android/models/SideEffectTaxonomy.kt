package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/**
 * What the server offers to log for a medication, in the words of the reader's
 * language, behind [ServerFeatureKey.sideEffectTaxonomy]. The picker draws it
 * as it comes, so an entry the server adds later needs no new version.
 */
@Serializable
data class SideEffectTaxonomy(val groups: List<Group>, val noteMaxLength: Int = noteLimit) {
    @Serializable
    data class Group(
        /** A name for the page, not the category of its entries. */
        val key: String,
        /** Null: no heading over the group. */
        val label: String? = null,
        val entries: List<Entry>,
    )

    @Serializable
    data class Entry(
        /** Goes back to the server as it came, also when the app does not know it. */
        val entry: String,
        val label: String,
        /** A note has to be written before it can be saved. */
        val noteRequired: Boolean = false,
    )

    val entries: List<Entry>
        get() = groups.flatMap { it.entries }

    fun entry(name: String): Entry? = entries.firstOrNull { it.entry == name }

    companion object {
        /** The length of a note in UTF-16 units on every server. */
        const val noteLimit = 280
    }
}

// omitted: entriesBeforeTaxonomy: the queue has no gate by feature yet, that is the package of the queue; such an entry can only be picked where the server listed it
// inlined: id: the name of an entry and the key of a group, where a list needs one

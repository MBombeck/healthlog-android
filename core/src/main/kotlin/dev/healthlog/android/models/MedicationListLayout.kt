package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/** The order the person gave their medications. */
@Serializable(with = MedicationListLayout.Serializer::class)
data class MedicationListLayout(
    val version: Int = 1,
    /** Ids, the first on top. */
    val order: List<String> = emptyList(),
    val updatedAt: String? = null,
) {
    /** What the order does not name keeps its place behind what it does. */
    fun <M> applied(to: List<M>, id: (M) -> String): List<M> {
        if (order.isEmpty()) return to
        val rank = mutableMapOf<String, Int>()
        order.forEachIndexed { index, element -> rank.getOrPut(element) { index } }
        return to.sortedBy { rank[id(it)] ?: Int.MAX_VALUE }
    }

    internal object Serializer : HandWrittenCodable<MedicationListLayout>("MedicationListLayout") {
        override fun init(c: KeyedDecodingContainer) = MedicationListLayout(
            version = tryOrNull { c.decode<Int>("version") } ?: 1,
            order = tryOrNull { c.decode<List<String>>("order") }.orEmpty(),
            updatedAt = tryOrNull { c.decodeIfPresent<String>("updatedAt") },
        )
    }

    companion object {
        const val orderMaxEntries = 200
        val default = MedicationListLayout()
    }
}

/** What a change of the order sends. A field that is left out stays as it is on the server. */
@Serializable
data class MedicationListLayoutPatch(val order: List<String>? = null, @Required val version: Int = 1)

// omitted: MedicationListView: it has one case, the cards
// omitted: cards, view: how the medications stand on the wide start page of the web

package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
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

// omitted: MedicationListView: it has one case, the cards
// omitted: MedicationListLayoutPatch: changing the order comes with the page that does

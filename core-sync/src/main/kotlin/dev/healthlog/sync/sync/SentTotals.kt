package dev.healthlog.sync.sync

import dev.healthlog.sync.api.BatchResponse
import dev.healthlog.sync.api.WireAggregate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

/**
 * What this phone sent as the total of one day: the number the server confirmed,
 * and those that went out since and were never answered, the oldest first.
 */
@Serializable
data class SentTotal(val confirmed: Double? = null, val open: List<Double> = emptyList()) {
    /** Everything the server may hold from this phone. */
    val possible: List<Double> get() = listOfNotNull(confirmed) + open

    /** This day once [value] is on its way. Of too many without an answer the oldest go, never the confirmed one. */
    fun sending(value: Double): SentTotal =
        copy(open = (open.filter { it != value } + value).takeLast(MAX_POSSIBLE - listOfNotNull(confirmed).size))

    /** The wire field: null for a day never sent, one number, or a list after a lost answer. */
    fun wire(): JsonElement = when (possible.size) {
        0 -> JsonNull
        1 -> JsonPrimitive(possible.single())
        else -> JsonArray(possible.map(::JsonPrimitive))
    }

    companion object {
        /** The server takes at most four numbers in one list. */
        const val MAX_POSSIBLE = 4
    }
}

/**
 * The totals this phone sent, by metric and day. The server lowers a stored
 * total only for the phone it came from, and that phone proves it with the
 * number it sent (`replaces`). A phone that knows only part of a day, a new one
 * say, then never takes away the whole total another one sent.
 *
 * The numbers belong to this phone. They lie in a file of their own that no
 * backup and no device transfer carries along (`data_extraction_rules` of the
 * app): a new phone holding them would take the whole total for its own and
 * lower it. They go with the pairing ([SyncStore.clear]) and with a type the
 * server no longer lists.
 */
internal class SentTotals(private val store: SyncStore) {
    suspend fun of(metric: String, day: String): SentTotal? = store.load(key(metric)).totals[day]

    /**
     * Notes every day total of [batch] as on its way, and names in each what the
     * server may hold from this phone when it takes that ([tells]). Before
     * [wholeFrom] Health Connect may keep part of a day back, because the history
     * permission is missing: such a total can raise a day and never lower it.
     */
    suspend fun sending(batch: Batch, tells: Boolean, wholeFrom: LocalDate? = null): Batch {
        val before = batch.aggregates.map { a -> if (a.isDayTotal) of(a.metric, a.day!!) ?: SentTotal() else null }
        note(batch.aggregates.zip(before) { a, known -> known?.let { a to it.sending(a.value!!) } }.filterNotNull())
        if (!tells) return batch
        return batch.copy(aggregates = batch.aggregates.zip(before) { a, known ->
            when {
                known == null -> a
                wholeFrom != null && LocalDate.parse(a.day) < wholeFrom -> a.copy(replaces = JsonNull)
                else -> a.copy(replaces = known.wire())
            }
        })
    }

    /**
     * A total the server holds is the one it holds from now on. One it did not
     * take leaves what was known before; that includes `lower_than_stored`, which
     * is settled and no failure. Without an answer the day stays open.
     */
    suspend fun settled(batch: Batch, before: Map<Pair<String, String>, SentTotal?>, answer: BatchResponse) {
        val known = answer.results.filter { it.kind == "aggregate" }.mapNotNull { result ->
            val a = batch.aggregates.getOrNull(result.index)?.takeIf { it.isDayTotal } ?: return@mapNotNull null
            when (result.status) {
                in Tally.STORED -> a to SentTotal(confirmed = a.value)
                in Tally.NOT_STORED -> a to (before[a.metric to a.day!!] ?: SentTotal())
                else -> null
            }
        }
        note(known)
    }

    /** What is known now of every day total in [batch]. */
    suspend fun known(batch: Batch): Map<Pair<String, String>, SentTotal?> =
        batch.aggregates.filter { it.isDayTotal }.associate { (it.metric to it.day!!) to of(it.metric, it.day) }

    suspend fun forget(metric: String) {
        if (store.load(key(metric)) != TypeState()) store.save(key(metric), TypeState())
    }

    private suspend fun note(totals: List<Pair<WireAggregate, SentTotal>>) {
        for ((metric, days) in totals.groupBy { it.first.metric }) {
            val st = store.load(key(metric))
            val noted = st.totals + days.associate { (a, total) -> a.day!! to total }
            store.save(key(metric), st.copy(totals = noted.filterValues { it.possible.isNotEmpty() }))
        }
    }

    companion object {
        /** Where the store keeps them, one entry per metric. */
        const val STATE = "SentTotals"

        fun key(metric: String): String = "$STATE.$metric"
    }
}

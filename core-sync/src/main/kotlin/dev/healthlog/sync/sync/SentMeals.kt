package dev.healthlog.sync.sync

import dev.healthlog.sync.api.ApiException
import dev.healthlog.sync.api.BatchResponse
import dev.healthlog.sync.api.StateResponse
import dev.healthlog.sync.api.WireJson
import dev.healthlog.sync.api.WireRecord
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Says with every meal what this phone sent for it last (`replaces`), for a
 * server that asks for it. Such a server takes something out of a meal only for
 * the phone that names what is stored; a phone that knows half of it cannot
 * replace the whole. The day totals do the same in [SentTotals].
 *
 * What goes out is written to the [ledger] before it is sent. The mark that
 * names a meal comes only with an answer, so content without one goes out once
 * more, unchanged, before any other.
 */
internal class SentMeals(
    private val ledger: SentLedger,
    private val server: StateResponse,
    private val send: suspend (Batch) -> BatchResponse?,
) {
    suspend fun send(batch: Batch): BatchResponse? {
        if (!server.takesMealReplaces) return send.invoke(batch)
        val contents = contents(batch)
        val owed = ledger.load(MEAL, contents.keys)
            .filter { (id, sent) -> sent.open.isNotEmpty() && sent.open.last() != contents[id] }
        if (owed.isNotEmpty()) resend(owed, batch.phase)
        return sendNow(batch, contents)
    }

    /** The meals of [batch] as they will be compared, by id. */
    private fun contents(batch: Batch): Map<String, String> =
        batch.records.filter { it.type == MEAL }.associate { it.id to WireJson.encodeToString(WireRecord.serializer(), it) }

    private suspend fun sendNow(batch: Batch, contents: Map<String, String>): BatchResponse? {
        val marks = ledger.load(MEAL, contents.keys)
        ledger.save(MEAL, contents.mapValues { (id, content) -> Sent(marks[id]?.acked, listOf(content)) })
        val answer = send.invoke(
            batch.copy(records = batch.records.map { if (it.id in contents) it.copy(replaces = marks[it.id]?.acked?.let(::JsonPrimitive) ?: JsonNull) else it }),
        ) ?: return null

        val settled = mutableMapOf<String, Sent?>()
        for (result in answer.results) when (result.kind) {
            "record" -> batch.records.getOrNull(result.index)?.takeIf { it.id in contents }?.let {
                // Not stored: what was known before still holds.
                settled[it.id] = Sent(if (result.status in Tally.STORED) result.state else marks[it.id]?.acked)
            }
            "delete" -> batch.deletes.getOrNull(result.index)?.let { settled[it] = null }
        }
        ledger.save(MEAL, settled)
        return answer
    }

    /** The meals whose last content got no answer, once more as they were. */
    private suspend fun resend(owed: Map<String, Sent>, phase: String) {
        val records = owed.values.mapNotNull {
            runCatching { WireJson.decodeFromString(WireRecord.serializer(), it.open.last()) }.getOrNull()
        }
        val batch = Batch(records, emptyList(), emptyList(), phase)
        try {
            if (records.isNotEmpty()) sendNow(batch, contents(batch))
        } catch (e: ApiException.Failed) {
            // Refused as a whole: it was never stored, and must not hold back what the meal is now.
            if (e.code !in RefusalBrake.SPLITTABLE) throw e
            ledger.save(MEAL, owed.mapValues { (_, sent) -> Sent(sent.acked) })
        }
    }

    companion object {
        const val MEAL = "NutritionRecord"
    }
}

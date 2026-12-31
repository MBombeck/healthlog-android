package dev.healthlog.sync.sync

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.healthlog.sync.api.WireJson
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/**
 * The day totals 0.1.0 noted, in a file of its own. Without them the server
 * would not take a smaller total from this phone after the update: a phone
 * lowers only the number it can name. They move into the [SentDatabase] once.
 */
internal class EarlierTotals(private val context: Context) {
    @Serializable
    private data class Day(val confirmed: Double? = null, val open: List<Double> = emptyList())

    @Serializable
    private data class Metric(val totals: Map<String, Day> = emptyMap())

    private val exists: Boolean get() = context.preferencesDataStoreFile(NAME).exists()

    suspend fun moveTo(sent: SentDatabase) {
        if (!exists) return
        for ((key, value) in context.earlierTotals.data.first().asMap()) {
            val (scope, metric) = KEY.matchEntire(key.name)?.destructured ?: continue
            val days = runCatching { WireJson.decodeFromString(Metric.serializer(), value as String).totals }.getOrNull() ?: continue
            val ledger = sent.of(scope)
            val newer = ledger.load(metric, days.keys)
            ledger.save(metric, (days - newer.keys).mapValues { (_, day) -> Sent(day.confirmed?.toString(), day.open.map(Double::toString)) })
        }
        clear()
    }

    suspend fun clear() {
        if (exists) context.earlierTotals.edit { it.clear() }
    }

    private companion object {
        const val NAME = "sent_totals"
        val KEY = Regex("""type:(.+)/SentTotals\.(.+)""")
        val Context.earlierTotals by preferencesDataStore(name = NAME, corruptionHandler = startOver)
    }
}

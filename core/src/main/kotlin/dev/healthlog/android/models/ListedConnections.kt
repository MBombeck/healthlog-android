package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * What `GET /api/integrations/status` lists, for a server without the overview
 * (before 1.50.0). Google Health, Garmin and Dawarich came one after another:
 * a source it does not list has no row.
 */
@Serializable(with = ListedConnections.Serializer::class)
data class ListedConnections(val integrations: List<Entry>) {
    @Serializable(with = EntrySerializer::class)
    data class Entry(val integration: String?, val connected: Boolean, val health: ConnectionHealth?)

    fun entry(provider: ConnectionProvider): Entry? = integrations.firstOrNull { it.integration == provider.rawValue }

    internal object EntrySerializer : HandWrittenCodable<Entry>("ListedConnections.Entry") {
        override fun init(c: KeyedDecodingContainer) = Entry(
            integration = tryOrNull { c.decodeIfPresent<String>("integration") },
            connected = tryOrNull { c.decodeIfPresent<Boolean>("connected") } ?: false,
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
        )
    }

    internal object Serializer : HandWrittenCodable<ListedConnections>("ListedConnections") {
        override fun init(c: KeyedDecodingContainer) = ListedConnections(tryOrNull { c.decodeIfPresent<List<Entry>>("integrations") }.orEmpty())
    }
}

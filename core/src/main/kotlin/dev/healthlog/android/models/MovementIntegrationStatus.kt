package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** What `GET /api/integrations/status` says about Dawarich. */
@Serializable(with = DawarichIntegrationPayload.Serializer::class)
data class DawarichIntegrationPayload(val integrations: List<Entry>) {
    @Serializable(with = EntrySerializer::class)
    data class Entry(val integration: String?, val connected: Boolean, val health: ConnectionHealth?)

    val dawarich: Entry?
        get() = integrations.firstOrNull { it.integration == "dawarich" }

    internal object EntrySerializer : HandWrittenCodable<Entry>("DawarichIntegrationPayload.Entry") {
        override fun init(c: KeyedDecodingContainer) = Entry(
            integration = tryOrNull { c.decodeIfPresent<String>("integration") },
            connected = tryOrNull { c.decodeIfPresent<Boolean>("connected") } ?: false,
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
        )
    }

    internal object Serializer : HandWrittenCodable<DawarichIntegrationPayload>("DawarichIntegrationPayload") {
        override fun init(c: KeyedDecodingContainer) =
            DawarichIntegrationPayload(tryOrNull { c.decodeIfPresent<List<Entry>>("integrations") }.orEmpty())
    }
}

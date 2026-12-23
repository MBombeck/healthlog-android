package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** The answer of `GET /api/sync/state`. The server notes the time of the call; [lastSyncedAt] is the one before. */
@Serializable(with = ServerSyncStateDTO.Serializer::class)
data class ServerSyncStateDTO(
    val userId: String,
    val timezone: String,
    val lastSyncedAt: Instant?,
    val serverNow: Instant,
    val measurements: Measurements,
    /** The last change to a medication. Null on an older server. */
    val medications: Medications? = null,
    /** Changes of doses move this and not [medications]. */
    val intakes: Intakes? = null,
) {
    @Serializable(with = IntakesSerializer::class)
    data class Intakes(val lastUpdatedAt: Instant?, val liveCount: Int?, val tombstonedCount: Int?)

    @Serializable(with = MedicationsSerializer::class)
    data class Medications(val lastUpdatedAt: Instant?)

    @Serializable
    data class Measurements(val lastUpdatedAt: WireDate? = null, val liveCount: Int, val tombstonedCount: Int)

    internal object IntakesSerializer : HandWrittenCodable<Intakes>("ServerSyncStateDTO.Intakes") {
        override fun init(c: KeyedDecodingContainer) = Intakes(
            lastUpdatedAt = tryOrNull { c.decodeDateIfPresent("lastUpdatedAt") },
            liveCount = tryOrNull { c.decodeIfPresent<Int>("liveCount") },
            tombstonedCount = tryOrNull { c.decodeIfPresent<Int>("tombstonedCount") },
        )
    }

    internal object MedicationsSerializer : HandWrittenCodable<Medications>("ServerSyncStateDTO.Medications") {
        override fun init(c: KeyedDecodingContainer) = Medications(lastUpdatedAt = tryOrNull { c.decodeDateIfPresent("lastUpdatedAt") })
    }

    internal object Serializer : HandWrittenCodable<ServerSyncStateDTO>("ServerSyncStateDTO") {
        override fun init(c: KeyedDecodingContainer) = ServerSyncStateDTO(
            userId = c.decode<String>("userId"),
            timezone = c.decode<String>("timezone"),
            lastSyncedAt = c.decodeDateIfPresent("lastSyncedAt"),
            serverNow = c.decodeDate("serverNow"),
            measurements = c.decode<Measurements>("measurements"),
            medications = tryOrNull { c.decodeIfPresent<Medications>("medications") },
            intakes = tryOrNull { c.decodeIfPresent<Intakes>("intakes") },
        )
    }
}

// omitted: clockSkewSeconds: shown by the page about the sync

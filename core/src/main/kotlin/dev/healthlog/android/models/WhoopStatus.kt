package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** Swift declares it in `WhoopRepository.swift`. */
@Serializable(with = WhoopStatus.Serializer::class)
data class WhoopStatus(
    val connected: Boolean,
    val configured: Boolean?,
    val lastSyncedAt: Instant?,
    val connectedAt: Instant?,
    val tokenExpired: Boolean?,
    val tokenExpiresAt: Instant?,
    val backfillCompleted: Boolean?,
    val scope: String?,
    val health: ConnectionHealth? = null,
) {
    /** The judgement of the server where there is one, else the older flag. */
    val needsReconnect: Boolean
        get() = health?.needsReconnect ?: (tokenExpired == true)

    internal object Serializer : HandWrittenCodable<WhoopStatus>("WhoopStatus") {
        override fun init(c: KeyedDecodingContainer) = WhoopStatus(
            connected = c.decode<Boolean>("connected"),
            configured = c.decodeIfPresent<Boolean>("configured"),
            lastSyncedAt = c.decodeDateIfPresent("lastSyncedAt"),
            connectedAt = c.decodeDateIfPresent("connectedAt"),
            tokenExpired = tryOrNull { c.decodeIfPresent<Boolean>("tokenExpired") },
            tokenExpiresAt = c.decodeDateIfPresent("tokenExpiresAt"),
            backfillCompleted = c.decodeIfPresent<Boolean>("backfillCompleted"),
            scope = c.decodeIfPresent<String>("scope"),
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
        )
    }
}

@Serializable
data class WhoopTestResult(val ok: Boolean, val lastSyncedAt: WireDate? = null, val latencyMs: Int? = null)

@Serializable
data class WhoopResumeResult(val resumed: Boolean, val wasParked: Boolean? = null)

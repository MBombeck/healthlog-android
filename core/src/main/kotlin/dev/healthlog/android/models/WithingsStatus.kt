package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import java.time.Instant
import kotlinx.serialization.Serializable

/** Swift declares it in `WithingsIntegrationScreen.swift`. */
@Serializable(with = WithingsStatus.Serializer::class)
data class WithingsStatus(
    val connected: Boolean,
    val configured: Boolean?,
    val lastSyncedAt: Instant?,
    val connectedAt: Instant?,
    val tokenRefreshFailed: Boolean?,
    val tokenExpiresAt: Instant?,
    val scope: String?,
    val health: ConnectionHealth? = null,
) {
    internal object Serializer : HandWrittenCodable<WithingsStatus>("WithingsStatus") {
        override fun init(c: KeyedDecodingContainer) = WithingsStatus(
            connected = c.decode<Boolean>("connected"),
            configured = c.decodeIfPresent<Boolean>("configured"),
            lastSyncedAt = c.decodeDateIfPresent("lastSyncedAt"),
            connectedAt = c.decodeDateIfPresent("connectedAt"),
            tokenRefreshFailed = c.decodeIfPresent<Boolean>("tokenRefreshFailed"),
            tokenExpiresAt = c.decodeDateIfPresent("tokenExpiresAt"),
            scope = c.decodeIfPresent<String>("scope"),
            health = ConnectionHealth.tolerant(from = c, forKey = "health"),
        )
    }
}
